package com.example.salibandystreamingapp.infrastructure.streaming

import android.content.Context
import android.media.MediaCodec
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.pedro.common.ConnectChecker
import com.pedro.rtmp.rtmp.RtmpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import javax.inject.Inject

class RtmpStreamAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : StreamPublisherPort {

    private val _connectionStatus = MutableStateFlow<StreamStatus>(StreamStatus.Idle)
    override val connectionStatus: Flow<StreamStatus> = _connectionStatus.asStateFlow()

    private var retryCount = 0
    @Volatile private var connected = false

    /**
     * Set to true whenever we (re-)connect so that delta frames are dropped
     * until the first IDR (key) frame arrives. YouTube requires the first
     * video data after the AVC sequence header to be a key frame; sending a
     * delta frame first causes the stream to appear dead in the channel.
     */
    @Volatile private var waitingForKeyFrame = false

    /**
     * Cached SPS and PPS from the encoder's output-format-changed event.
     * Stored here so they can be (re-)sent to the RTMP client every time a
     * connection is successfully established, regardless of when the encoder
     * emits them relative to the RTMP handshake.
     */
    @Volatile private var cachedSps: ByteArray? = null
    @Volatile private var cachedPps: ByteArray? = null

    /**
     * Cached AAC audio parameters. YouTube requires a valid audio track —
     * without one the RTMP connection is accepted but the stream never appears
     * on the channel. Stored so they can be (re-)sent after every reconnect.
     */
    @Volatile private var cachedSampleRate: Int?     = null
    @Volatile private var cachedIsStereo  : Boolean? = null

    private val connectChecker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            _connectionStatus.value = StreamStatus.Connecting
        }

        override fun onConnectionSuccess() {
            connected = true
            waitingForKeyFrame = true   // require an IDR before sending video
            retryCount = 0
            // Re-send the AVC decoder-configuration record now that the RTMP
            // publish stream is open. This must happen after onConnectionSuccess,
            // not when the encoder first emits the format change, because the
            // RTMP handshake may not have completed at that earlier point.
            val sps = cachedSps
            val pps = cachedPps
            if (sps != null && pps != null) {
                rtmpClient.setVideoInfo(ByteBuffer.wrap(sps), ByteBuffer.wrap(pps), null)
            }
            // Re-send AAC parameters. YouTube requires a valid audio track;
            // without one the stream is connected at the RTMP level but the
            // channel shows nothing.
            val sr     = cachedSampleRate
            val stereo = cachedIsStereo
            if (sr != null && stereo != null) {
                rtmpClient.setAudioInfo(sr, stereo)
            }
            _connectionStatus.value = StreamStatus.Live
        }

        override fun onConnectionFailed(reason: String) {
            connected = false
            waitingForKeyFrame = false
            retryCount++
            _connectionStatus.value = StreamStatus.Error(reason, retryCount)
        }

        override fun onNewBitrate(bitrate: Long) { /* telemetry — ignored for now */ }

        override fun onDisconnect() {
            connected = false
            waitingForKeyFrame = false
            _connectionStatus.value = StreamStatus.Stopped
        }

        override fun onAuthError() {
            connected = false
            waitingForKeyFrame = false
            _connectionStatus.value = StreamStatus.Error("Authentication failed", retryCount)
        }

        override fun onAuthSuccess() { /* authenticated — connection continues */ }
    }

    private val rtmpClient: RtmpClient by lazy { RtmpClient(connectChecker) }

    /**
     * Reusable [MediaCodec.BufferInfo] for [publish].
     *
     * [publish] is called on the video-encoder callback thread or the audio
     * encoding coroutine — both single-threaded — so sharing one instance is safe
     * and avoids allocating a new object for every encoded frame (~30/s video +
     * ~100/s audio = hundreds of short-lived objects per second without pooling).
     */
    private val publishBufferInfo = MediaCodec.BufferInfo()

    override suspend fun connect(target: RtmpTarget): Result<Unit> {
        return try {
            rtmpClient.connect("${target.url}/${target.streamKey}")
            Result.success(Unit)
        } catch (e: Exception) {
            _connectionStatus.value = StreamStatus.Error(e.message ?: "Connection failed", retryCount)
            Result.failure(e)
        }
    }

    override suspend fun disconnect() {
        rtmpClient.disconnect()
        connected          = false
        waitingForKeyFrame = false
        retryCount         = 0
        // Clear cached codec parameters so a subsequent fresh session does not send
        // the previous session's AVC sequence header to YouTube in onConnectionSuccess().
        // A mismatched SPS/PPS causes YouTube to fail to decode the new stream even
        // though the RTMP connection succeeds — the broadcast never appears on the channel.
        // Do NOT clear these inside onDisconnect()/onConnectionFailed() because those
        // fire during auto-reconnect where the encoder keeps running and the cached
        // parameters are still valid.
        cachedSps        = null
        cachedPps        = null
        cachedSampleRate = null
        cachedIsStereo   = null
        _connectionStatus.value = StreamStatus.Stopped
    }

    /**
     * Cache the H.264 SPS + PPS so they can be forwarded to the RTMP client
     * at the right moment (after [onConnectionSuccess]). If the connection is
     * already live when this is called — e.g. on a codec reconfiguration —
     * the values are sent immediately and the key-frame gate is re-armed.
     */
    override fun setVideoInfo(sps: ByteArray, pps: ByteArray) {
        cachedSps = sps
        cachedPps = pps
        if (connected) {
            rtmpClient.setVideoInfo(ByteBuffer.wrap(sps), ByteBuffer.wrap(pps), null)
            waitingForKeyFrame = true   // re-arm: next video packet must be a key frame
        }
        // If not yet connected, the values will be sent inside onConnectionSuccess.
    }

    /**
     * Cache the AAC audio parameters and forward them to the RTMP client.
     * If the connection is already live the values are sent immediately;
     * otherwise they will be sent inside [onConnectionSuccess].
     */
    override fun setAudioInfo(sampleRate: Int, isStereo: Boolean) {
        cachedSampleRate = sampleRate
        cachedIsStereo   = isStereo
        if (connected) {
            rtmpClient.setAudioInfo(sampleRate, isStereo)
        }
    }

    /**
     * Re-arm the key-frame gate so delta frames are dropped until the next IDR.
     * Used when resuming live video after a replay so YouTube always receives a
     * decodeable frame first — without waiting for the next natural key-frame.
     */
    override fun armKeyFrameGate() {
        if (connected) waitingForKeyFrame = true
    }

    override fun publish(packet: EncodedPacket) {
        if (!connected) return

        // YouTube requires the very first video packet after the AVC sequence
        // header to be an IDR (key) frame. Drop delta frames until we see one.
        if (packet.isVideo && waitingForKeyFrame) {
            if (!packet.isKeyFrame) return
            waitingForKeyFrame = false
        }

        // Reuse the pre-allocated BufferInfo and wrap packet.data without copying.
        // ByteBuffer.wrap() is a zero-copy view; BufferInfo is reused to eliminate
        // per-frame object allocation at 30 fps video + ~100 fps audio.
        val buffer = ByteBuffer.wrap(packet.data)
        publishBufferInfo.offset             = 0
        publishBufferInfo.size               = packet.data.size
        publishBufferInfo.presentationTimeUs = packet.timestampUs
        publishBufferInfo.flags              = if (packet.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0

        if (packet.isVideo) {
            rtmpClient.sendVideo(buffer, publishBufferInfo)
        } else {
            rtmpClient.sendAudio(buffer, publishBufferInfo)
        }
    }
}

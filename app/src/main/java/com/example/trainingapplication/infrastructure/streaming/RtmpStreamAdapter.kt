package com.example.trainingapplication.infrastructure.streaming

import android.content.Context
import android.media.MediaCodec
import com.example.trainingapplication.domain.model.EncodedPacket
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.StreamStatus
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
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

    private val reconnectionPolicy = ReconnectionPolicy()
    private var retryCount = 0
    @Volatile private var connected = false

    private val connectChecker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            _connectionStatus.value = StreamStatus.Connecting
        }

        override fun onConnectionSuccess() {
            connected = true
            retryCount = 0
            _connectionStatus.value = StreamStatus.Live
        }

        override fun onConnectionFailed(reason: String) {
            connected = false
            retryCount++
            _connectionStatus.value = StreamStatus.Error(reason, retryCount)
        }

        override fun onNewBitrate(bitrate: Long) { /* telemetry — ignored for now */ }

        override fun onDisconnect() {
            connected = false
            _connectionStatus.value = StreamStatus.Stopped
        }

        override fun onAuthError() {
            connected = false
            _connectionStatus.value = StreamStatus.Error("Authentication failed", retryCount)
        }

        override fun onAuthSuccess() { /* authenticated — connection continues */ }
    }

    private val rtmpClient: RtmpClient by lazy { RtmpClient(connectChecker) }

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
        connected = false
        _connectionStatus.value = StreamStatus.Stopped
        retryCount = 0
    }

    override fun publish(packet: EncodedPacket) {
        if (!connected) return

        val buffer = ByteBuffer.wrap(packet.data)
        val info = MediaCodec.BufferInfo().apply {
            offset = 0
            size = packet.data.size
            presentationTimeUs = packet.timestampUs
            flags = if (packet.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        }

        if (packet.isVideo) {
            rtmpClient.sendVideo(buffer, info)
        } else {
            rtmpClient.sendAudio(buffer, info)
        }
    }
}

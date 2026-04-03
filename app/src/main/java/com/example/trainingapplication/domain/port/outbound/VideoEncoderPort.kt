package com.example.trainingapplication.domain.port.outbound

import com.example.trainingapplication.domain.model.EncoderConfig
import com.example.trainingapplication.domain.model.EncodedPacket
import com.example.trainingapplication.domain.model.VideoFrame
import kotlinx.coroutines.flow.Flow

interface VideoEncoderPort {
    fun configure(config: EncoderConfig)
    fun start()
    fun stop()
    fun queueFrame(frame: VideoFrame)
    val encodedPackets: Flow<EncodedPacket>
}

package com.example.trainingapplication.domain.port.outbound

import com.example.trainingapplication.domain.model.EncodedPacket
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.StreamStatus
import kotlinx.coroutines.flow.Flow

interface StreamPublisherPort {
    suspend fun connect(target: RtmpTarget): Result<Unit>
    suspend fun disconnect()
    fun publish(packet: EncodedPacket)
    val connectionStatus: Flow<StreamStatus>
}

package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import kotlinx.coroutines.flow.Flow

interface AudioEncoderPort {
    /** Start microphone capture and AAC encoding. */
    fun start()

    /** Stop capture and release all resources. */
    fun stop()

    /** Encoded AAC packets ready to be forwarded to the stream publisher. */
    val encodedPackets: Flow<EncodedPacket>

    /**
     * Emits (sampleRate, isStereo) once when the encoder starts.
     * Must be forwarded to [StreamPublisherPort.setAudioInfo] so the RTMP
     * client can build the AAC sequence header before sending audio frames.
     * replay = 1 so a late subscriber (e.g. after a reconnect) still receives it.
     */
    val audioInfo: Flow<Pair<Int, Boolean>>
}

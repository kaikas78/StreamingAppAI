package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import kotlinx.coroutines.flow.Flow

interface AudioEncoderPort {
    /** Start microphone capture and AAC encoding. */
    fun start()

    /** Stop capture and release all resources. */
    fun stop()

    /**
     * Mutes/unmutes the operator-facing microphone toggle. The microphone
     * keeps being captured and AAC-encoded either way — [muted] just
     * substitutes silence for the real PCM samples before they're encoded,
     * so [encodedPackets] never stops flowing. Stopping the audio track
     * outright (or gating it, the way video replay does) makes YouTube flag
     * the stream for missing/too-low audio packets — see the "Audio always
     * flows to the publisher — never gated" comment in
     * StreamingViewModel.startStream for the same constraint on the replay
     * path. Safe to call before [start] — the flag is just remembered for
     * when capture begins.
     */
    fun setMuted(muted: Boolean)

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

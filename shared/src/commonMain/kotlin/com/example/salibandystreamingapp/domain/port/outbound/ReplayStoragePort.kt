package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.SavedReplay

/**
 * Persists instant-replay clips (video-only H.264) to their own MP4 file on
 * local storage, and reads them back out as [EncodedPacket]s so a saved clip
 * can be fed into the live stream through the exact same path a live replay
 * already uses.
 */
interface ReplayStoragePort {
    /**
     * Muxes [videoPackets] into a new MP4 file and returns its metadata.
     *
     * [sps]/[pps] must be the raw NAL payloads WITHOUT an Annex-B start code —
     * i.e. exactly what [VideoEncoderPort.videoInfo] emits — the adapter adds
     * the start code back itself before handing them to the video track's
     * [android.media.MediaFormat].
     */
    suspend fun saveReplay(
        videoPackets: List<EncodedPacket>,
        sps: ByteArray,
        pps: ByteArray,
        width: Int,
        height: Int,
        label: String,
        periodNumber: Int? = null,
    ): Result<SavedReplay>

    /** All replays saved so far this app session, most recent first. */
    suspend fun listReplays(): List<SavedReplay>

    /** Reads [replay]'s video track back out as packets ready to publish live. */
    suspend fun loadReplayPackets(replay: SavedReplay): Result<List<EncodedPacket>>

    /** Deletes one saved replay's file. */
    suspend fun deleteReplay(replay: SavedReplay): Result<Unit>

    /** Deletes every saved replay — call when a new stream session starts. */
    suspend fun clearAll()
}

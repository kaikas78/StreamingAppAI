package com.example.salibandystreamingapp.infrastructure.streaming

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Thread-safe ring buffer that holds the most recent [maxDurationMs] milliseconds
 * of [EncodedPacket]s produced by the encoder.
 *
 * Packets are added from the encoder coroutine (IO dispatcher) and snapshot() is
 * called from the ViewModel coroutine on Main — hence the read/write lock.
 */
class ReplayBuffer(private val maxDurationMs: Long = 20_000L) {

    private val lock    = ReentrantReadWriteLock()
    private val packets = ArrayDeque<EncodedPacket>()

    /** Add a packet and evict any packets that fall outside the rolling window. */
    fun add(packet: EncodedPacket) = lock.write {
        packets.addLast(packet)
        trim()
    }

    /**
     * Return a copy of the last [requestedDurationMs] of video packets, starting
     * from the latest key frame that fits within the window.
     *
     * Audio packets whose timestamps fall within the selected video window are
     * interleaved back in so the replay has sound.
     *
     * Returns an empty list if the buffer is empty or no key frame is found.
     */
    fun snapshot(requestedDurationMs: Long): List<EncodedPacket> = lock.read {
        if (packets.isEmpty()) return@read emptyList()

        val windowUs   = requestedDurationMs * 1_000L
        val lastUs     = packets.last { it.isVideo }.timestampUs
        val windowStart = lastUs - windowUs

        // Find the FIRST key frame at or after windowStart so the replay covers the
        // full requested window. indexOfLast would pick the latest key frame inside
        // the window, giving only a very short clip near the end of the buffer.
        val keyFrameIdx = packets.indexOfFirst { it.isVideo && it.isKeyFrame && it.timestampUs >= windowStart }
        if (keyFrameIdx < 0) return@read emptyList()

        val keyFrameUs = packets[keyFrameIdx].timestampUs

        // Collect all video packets from keyFrameIdx onward, plus all audio packets
        // whose timestamp falls within [keyFrameUs .. lastUs].
        packets.filterIndexed { idx, pkt ->
            (pkt.isVideo  && idx >= keyFrameIdx) ||
            (!pkt.isVideo && pkt.timestampUs in keyFrameUs..lastUs)
        }
    }

    /** Trim packets older than [maxDurationMs] from the front of the buffer. */
    private fun trim() {
        if (packets.size < 2) return
        val latestUs = packets.last().timestampUs
        while (packets.size > 1) {
            val oldestUs = packets.first().timestampUs
            if (latestUs - oldestUs <= maxDurationMs * 1_000L) break
            packets.removeFirst()
        }
    }

    fun clear() = lock.write { packets.clear() }
}

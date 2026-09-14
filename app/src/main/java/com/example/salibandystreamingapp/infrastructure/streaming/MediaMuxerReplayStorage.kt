package com.example.salibandystreamingapp.infrastructure.streaming

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.SavedReplay
import com.example.salibandystreamingapp.domain.port.outbound.ReplayStoragePort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ReplayStorage"

/**
 * MediaCodec's AVC encoder emits csd-0/csd-1 (SPS/PPS) WITH a leading Annex-B
 * start code — [com.example.salibandystreamingapp.infrastructure.encoder.MediaCodecAdapter]
 * strips it before forwarding SPS/PPS to the RTMP client, so it must be added
 * back here before handing them to [MediaFormat] for muxing.
 */
private val ANNEX_B_START_CODE = byteArrayOf(0, 0, 0, 1)

/**
 * Stores instant-replay clips as their own MP4 file (video-only, no audio —
 * matching how a live replay already omits audio) using [MediaMuxer], and
 * reads them back out with [MediaExtractor] as plain [EncodedPacket]s, ready
 * to feed into [com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort]
 * exactly like a live replay's buffered packets.
 *
 * Files live in app-private storage (`filesDir/replays`) — no storage
 * permission needed, but they aren't visible in the phone's gallery/file
 * manager either.
 */
@Singleton
class MediaMuxerReplayStorage @Inject constructor(
    @ApplicationContext private val context: Context
) : ReplayStoragePort {

    private val replaysDir: File by lazy {
        File(context.filesDir, "replays").apply { mkdirs() }
    }

    // Metadata (label, precise duration) isn't embedded in the MP4 itself, so it's
    // kept here for this process's lifetime. Rebuilt (with generic labels) from
    // whatever files are still on disk if the process was killed and restarted.
    private val index = mutableListOf<SavedReplay>()
    private var indexLoaded = false

    override suspend fun saveReplay(
        videoPackets: List<EncodedPacket>,
        sps: ByteArray,
        pps: ByteArray,
        width: Int,
        height: Int,
        label: String,
        periodNumber: Int?,
    ): Result<SavedReplay> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoPackets.isNotEmpty()) { "No video packets to save" }
            val id = UUID.randomUUID().toString()
            val file = File(replaysDir, "replay_$id.mp4")

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(ANNEX_B_START_CODE + sps))
                setByteBuffer("csd-1", ByteBuffer.wrap(ANNEX_B_START_CODE + pps))
            }

            val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val videoTrack = muxer.addTrack(format)
            muxer.start()

            val firstUs = videoPackets.first().timestampUs
            val bufferInfo = MediaCodec.BufferInfo()
            try {
                for (packet in videoPackets) {
                    val buffer = ByteBuffer.wrap(packet.data)
                    bufferInfo.set(
                        0,
                        packet.data.size,
                        packet.timestampUs - firstUs,
                        if (packet.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    )
                    muxer.writeSampleData(videoTrack, buffer, bufferInfo)
                }
            } finally {
                muxer.stop()
                muxer.release()
            }

            val durationMs = (videoPackets.last().timestampUs - firstUs) / 1_000L
            val saved = SavedReplay(
                id = id,
                filePath = file.absolutePath,
                createdAtMs = System.currentTimeMillis(),
                durationMs = durationMs,
                label = label,
                periodNumber = periodNumber,
            )
            ensureIndexLoaded()
            index.add(0, saved)
            saved
        }.onFailure { e -> Log.e(TAG, "Failed to save replay", e) }
    }

    override suspend fun listReplays(): List<SavedReplay> = withContext(Dispatchers.IO) {
        ensureIndexLoaded()
        index.toList()
    }

    override suspend fun loadReplayPackets(replay: SavedReplay): Result<List<EncodedPacket>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(replay.filePath)
                    val trackIndex = (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
                    } ?: throw IllegalStateException("No video track in ${replay.filePath}")
                    extractor.selectTrack(trackIndex)

                    val packets = mutableListOf<EncodedPacket>()
                    // 2 MB comfortably covers a single 1080p key frame at the app's bitrates.
                    val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
                    while (true) {
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        val data = ByteArray(size)
                        buffer.get(data)
                        val isKeyFrame = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                        packets.add(
                            EncodedPacket(
                                data = data,
                                timestampUs = extractor.sampleTime,
                                isKeyFrame = isKeyFrame,
                                isVideo = true,
                            )
                        )
                        extractor.advance()
                    }
                    packets
                } finally {
                    extractor.release()
                }
            }.onFailure { e -> Log.e(TAG, "Failed to read replay ${replay.filePath}", e) }
        }

    override suspend fun deleteReplay(replay: SavedReplay): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            File(replay.filePath).delete()
            ensureIndexLoaded()
            // removeAll() returns Boolean — discard it so runCatching infers
            // Result<Unit>, matching this function's declared return type.
            index.removeAll { it.id == replay.id }
            Unit
        }
    }

    override suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            replaysDir.listFiles()?.forEach { it.delete() }
            index.clear()
            indexLoaded = true
        }
    }

    private fun ensureIndexLoaded() {
        if (indexLoaded) return
        indexLoaded = true
        val existing = replaysDir.listFiles { f -> f.extension == "mp4" }.orEmpty()
        for (file in existing) {
            if (index.any { it.filePath == file.absolutePath }) continue
            index.add(
                SavedReplay(
                    id = file.nameWithoutExtension.removePrefix("replay_"),
                    filePath = file.absolutePath,
                    createdAtMs = file.lastModified(),
                    durationMs = 0L,
                    label = "Replay",
                )
            )
        }
        index.sortByDescending { it.createdAtMs }
    }
}

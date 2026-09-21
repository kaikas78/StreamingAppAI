package com.example.salibandystreamingapp.infrastructure.encoder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.port.outbound.AudioEncoderPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Captures microphone audio via [AudioRecord] and encodes it to AAC-LC using
 * [MediaCodec]. Emits [EncodedPacket] objects with [EncodedPacket.isVideo] = false
 * so the RTMP publisher can multiplex them alongside the video stream.
 *
 * YouTube Live requires an audio track — without it the stream is accepted at
 * the RTMP level but never appears on the channel.
 */
class MediaCodecAudioAdapter @Inject constructor() : AudioEncoderPort {

    companion object {
        private const val SAMPLE_RATE   = 44_100   // Hz — standard for AAC-LC
        private const val CHANNEL_COUNT = 1        // mono
        private const val IS_STEREO     = false
        private const val BIT_RATE      = 96_000   // 96 kbps
        private const val CHANNEL_CFG   = AudioFormat.CHANNEL_IN_MONO
    }

    private val _encodedPackets = MutableSharedFlow<EncodedPacket>(extraBufferCapacity = 64)
    override val encodedPackets: Flow<EncodedPacket> = _encodedPackets.asSharedFlow()

    // replay = 1 so a subscriber that arrives after start() still gets the info.
    private val _audioInfo = MutableSharedFlow<Pair<Int, Boolean>>(replay = 1)
    override val audioInfo: Flow<Pair<Int, Boolean>> = _audioInfo.asSharedFlow()

    private val scope       = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var encodingJob : Job? = null

    // Kept as instance fields only so stop() can clean up if the coroutine is
    // cancelled before the finally block has a chance to run.
    @Volatile private var audioRecord: AudioRecord? = null
    @Volatile private var mediaCodec : MediaCodec?  = null

    // Read on the encoding thread on every PCM chunk (runEncoding's loop),
    // written from the UI thread via setMuted() — plain @Volatile is enough
    // since it's a single flag with no compound state to keep consistent.
    @Volatile private var isMuted = false

    override fun setMuted(muted: Boolean) {
        isMuted = muted
    }

    @SuppressLint("MissingPermission")
    override fun start() {
        if (encodingJob?.isActive == true) return
        encodingJob = scope.launch { runEncoding() }
    }

    override fun stop() {
        encodingJob?.cancel()
        encodingJob = null
        // Resources are also released inside the coroutine's finally block.
        // Null them here first so the finally block skips double-release.
        audioRecord?.run { runCatching { stop() }; runCatching { release() } }
        audioRecord = null
        mediaCodec?.run { runCatching { stop() }; runCatching { release() } }
        mediaCodec = null
    }

    // ── Private ───────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private suspend fun runEncoding() = withContext(Dispatchers.IO) {
        val minBuf  = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CFG, AudioFormat.ENCODING_PCM_16BIT)
        val recBuf  = maxOf(minBuf * 2, 8192)

        val record  = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE, CHANNEL_CFG,
            AudioFormat.ENCODING_PCM_16BIT,
            recBuf
        ).also { audioRecord = it }

        val format  = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNEL_COUNT
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE,    BIT_RATE)
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, recBuf)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            .also { mediaCodec = it }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        // Emit audio parameters so the RTMP adapter can build the AAC
        // sequence header before any audio frames are sent.
        _audioInfo.emit(Pair(SAMPLE_RATE, IS_STEREO))

        record.startRecording()

        val pcm   = ByteArray(recBuf)
        val bInfo = MediaCodec.BufferInfo()

        try {
            while (isActive) {
                // Read a chunk of PCM from the microphone.
                val read = record.read(pcm, 0, pcm.size)
                if (read <= 0) continue

                // Muted: zero out the captured samples rather than skipping
                // this chunk or stopping capture — the encoder keeps
                // producing real (silent) AAC frames on schedule, so the
                // audio track and its packet cadence look completely normal
                // to the RTMP publisher and to YouTube.
                if (isMuted) java.util.Arrays.fill(pcm, 0, read, 0)

                // Feed PCM into the encoder.
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    codec.getInputBuffer(inIdx)?.apply { clear(); put(pcm, 0, read) }
                    codec.queueInputBuffer(
                        inIdx, 0, read,
                        System.nanoTime() / 1_000L, // presentation time in µs
                        0
                    )
                }

                // Drain all available encoded AAC frames.
                while (isActive) {
                    val outIdx = codec.dequeueOutputBuffer(bInfo, 0L)
                    if (outIdx < 0) break

                    // Skip the codec-config (ASC) packet — pedro constructs
                    // the AAC sequence header itself from setAudioInfo().
                    val isConfig = bInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!isConfig && bInfo.size > 0) {
                        val data = ByteArray(bInfo.size)
                        codec.getOutputBuffer(outIdx)?.get(data)
                        _encodedPackets.emit(
                            EncodedPacket(
                                data        = data,
                                timestampUs = bInfo.presentationTimeUs,
                                isKeyFrame  = false,
                                isVideo     = false
                            )
                        )
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
        } finally {
            audioRecord = null
            mediaCodec  = null
            runCatching { record.stop();  record.release()  }
            runCatching { codec.stop();   codec.release()   }
        }
    }
}

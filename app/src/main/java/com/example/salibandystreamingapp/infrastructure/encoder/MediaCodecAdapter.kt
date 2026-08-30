package com.example.salibandystreamingapp.infrastructure.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.util.Log
import android.media.MediaFormat
import android.view.Surface
import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.VideoFrame
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject

private const val TAG = "MediaCodecAdapter"

class MediaCodecAdapter @Inject constructor() : VideoEncoderPort {

    private var mediaCodec: MediaCodec? = null
    // The input Surface produced by createInputSurface(); must exist before start().
    private var inputSurface: Surface? = null

    // 60 = 2 s of encoded frames at 30 fps — large enough to absorb short bursts
    // without dropping packets while the RTMP publisher catches up.
    private val _encodedPackets = MutableSharedFlow<EncodedPacket>(extraBufferCapacity = 60)
    override val encodedPackets: Flow<EncodedPacket> = _encodedPackets.asSharedFlow()

    /**
     * Emits the (SPS, PPS) pair once when the codec produces its first output-format
     * change. Replay = 1 so late subscribers still receive it.
     */
    private val _videoInfo = MutableSharedFlow<Pair<ByteArray, ByteArray>>(replay = 1)
    override val videoInfo: Flow<Pair<ByteArray, ByteArray>> = _videoInfo.asSharedFlow()

    override fun configure(config: EncoderConfig) {
        // Release any previous instance first so we start clean.
        releaseCodecSafely()
        // Clear stale SPS/PPS from the previous session so the new subscriber
        // in startStream() doesn't immediately receive old codec parameters.
        // The new codec will emit a fresh format-change event once it starts.
        _videoInfo.resetReplayCache()

        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            config.resolution.width,
            config.resolution.height
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.frameRate)
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, config.keyFrameIntervalSeconds)

            // H.264 High profile (vs Baseline) gets better compression at the same
            // bitrate — more B-frames, CABAC entropy coding.  Level 4.1 covers
            // 1080p30 within YouTube's limits.
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            setInteger(MediaFormat.KEY_LEVEL,   MediaCodecInfo.CodecProfileLevel.AVCLevel41)

            // Hint to the codec that this is a real-time stream (priority 0) and
            // that it should target the requested frame rate as its operating speed.
            // This lets the driver scheduler assign higher CPU priority to encoding
            // threads, reducing frame-delivery jitter.
            setInteger(MediaFormat.KEY_PRIORITY,        0)               // 0 = real-time
            setInteger(MediaFormat.KEY_OPERATING_RATE,  config.frameRate)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}

            /**
             * Fired when the codec is ready to produce frames. Extract the SPS ("csd-0")
             * and PPS ("csd-1") from the new format and emit them so they can be forwarded
             * to the RTMP client as the AVC decoder-configuration record.
             */
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                val spsBuffer = format.getByteBuffer("csd-0") ?: return
                val ppsBuffer = format.getByteBuffer("csd-1") ?: return
                // Android's MediaCodec AVC encoder includes Annex-B start codes
                // (00 00 00 01) in csd-0 and csd-1. Pedro's RtmpClient expects
                // raw NAL unit data without those start codes, so strip them here.
                val sps = stripAnnexBStartCode(ByteArray(spsBuffer.remaining()).also { spsBuffer.get(it) })
                val pps = stripAnnexBStartCode(ByteArray(ppsBuffer.remaining()).also { ppsBuffer.get(it) })
                _videoInfo.tryEmit(Pair(sps, pps))
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {}

            override fun onOutputBufferAvailable(
                codec: MediaCodec,
                index: Int,
                info: MediaCodec.BufferInfo
            ) {
                // Codec-config buffers (SPS/PPS) are handled via onOutputFormatChanged.
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    codec.releaseOutputBuffer(index, false); return
                }
                // Guard against zero-size buffers (can occur on some emulators).
                if (info.size <= 0) { codec.releaseOutputBuffer(index, false); return }

                val buffer = codec.getOutputBuffer(index) ?: run {
                    codec.releaseOutputBuffer(index, false); return
                }
                val data = ByteArray(info.size)
                buffer.get(data)
                val isKeyFrame = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                _encodedPackets.tryEmit(
                    EncodedPacket(
                        data        = data,
                        timestampUs = info.presentationTimeUs,
                        isKeyFrame  = isKeyFrame,
                        isVideo     = true
                    )
                )
                codec.releaseOutputBuffer(index, false)
            }
        })

        // createInputSurface() MUST be called after configure() and before start()
        // when using COLOR_FormatSurface — otherwise start() throws IllegalStateException.
        inputSurface = codec.createInputSurface()
        mediaCodec = codec
    }

    override fun start() {
        mediaCodec?.start()
    }

    override fun stop() {
        releaseCodecSafely()
    }

    // With Surface-based encoding, frames flow via the input Surface, not this method.
    override fun queueFrame(frame: VideoFrame) {}

    /**
     * Signal MediaCodec to produce an IDR (Instantaneous Decoder Refresh) frame
     * on the next opportunity. This is used to ensure the live stream resumes
     * with a fully self-contained frame after a replay segment, so YouTube can
     * decode immediately without waiting for the next natural key-frame interval.
     */
    override fun requestKeyFrame() {
        val codec = mediaCodec ?: return
        try {
            val params = android.os.Bundle().apply {
                putInt(android.media.MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            codec.setParameters(params)
        } catch (e: Exception) {
            // Previously swallowed silently. This request backs the post-replay
            // live handoff (RtmpStreamAdapter re-arms a gate expecting the IDR
            // this triggers) — if it throws, that gate would have no way to
            // clear itself until KEY_FRAME_WAIT_TIMEOUT_MS's fallback there
            // kicks in. Logging it at least makes a repeat of that failure
            // mode diagnosable instead of a silent, unexplained video stall.
            Log.w(TAG, "requestKeyFrame() failed — post-replay handoff will rely on " +
                "RtmpStreamAdapter's key-frame gate timeout instead of a fresh IDR", e)
        }
    }

    /** The Surface the camera (or GL compositor) should draw into to feed the encoder. */
    override fun getInputSurface(): Surface? = inputSurface

    // ── Internal helpers ──────────────────────────────────────────────────

    /**
     * Strip a 3- or 4-byte Annex-B start code (00 00 01 or 00 00 00 01) from
     * the front of a NAL unit if one is present. Returns the array unchanged
     * if no start code is found.
     */
    private fun stripAnnexBStartCode(nalUnit: ByteArray): ByteArray = when {
        nalUnit.size >= 4 &&
            nalUnit[0] == 0x00.toByte() && nalUnit[1] == 0x00.toByte() &&
            nalUnit[2] == 0x00.toByte() && nalUnit[3] == 0x01.toByte() ->
            nalUnit.copyOfRange(4, nalUnit.size)
        nalUnit.size >= 3 &&
            nalUnit[0] == 0x00.toByte() && nalUnit[1] == 0x00.toByte() &&
            nalUnit[2] == 0x01.toByte() ->
            nalUnit.copyOfRange(3, nalUnit.size)
        else -> nalUnit
    }

    private fun releaseCodecSafely() {
        val codec = mediaCodec ?: return
        mediaCodec   = null
        inputSurface = null
        try { codec.stop() }    catch (_: Exception) {}
        try { codec.release() } catch (_: Exception) {}
    }
}

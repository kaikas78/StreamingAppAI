package com.example.salibandystreamingapp.infrastructure.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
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

class MediaCodecAdapter @Inject constructor() : VideoEncoderPort {

    private var mediaCodec: MediaCodec? = null
    // The input Surface produced by createInputSurface(); must exist before start().
    private var inputSurface: Surface? = null

    private val _encodedPackets = MutableSharedFlow<EncodedPacket>(extraBufferCapacity = 10)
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

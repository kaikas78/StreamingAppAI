package com.example.trainingapplication.infrastructure.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.view.Surface
import com.example.trainingapplication.domain.model.EncoderConfig
import com.example.trainingapplication.domain.model.EncodedPacket
import com.example.trainingapplication.domain.model.VideoFrame
import com.example.trainingapplication.domain.port.outbound.VideoEncoderPort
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
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {}
            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {}
            override fun onOutputBufferAvailable(
                codec: MediaCodec,
                index: Int,
                info: MediaCodec.BufferInfo
            ) {
                // Guard against negative/zero size buffers (can occur on some emulators).
                if (info.size <= 0) { codec.releaseOutputBuffer(index, false); return }
                val buffer = codec.getOutputBuffer(index) ?: run {
                    codec.releaseOutputBuffer(index, false); return
                }
                val data = ByteArray(info.size)
                buffer.get(data)
                val isKeyFrame = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                _encodedPackets.tryEmit(
                    EncodedPacket(
                        data = data,
                        timestampUs = info.presentationTimeUs,
                        isKeyFrame = isKeyFrame,
                        isVideo = true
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
    fun getInputSurface(): Surface? = inputSurface

    // ── Internal helpers ──────────────────────────────────────────────────

    /**
     * Stops and releases the codec, ignoring any exceptions thrown during
     * teardown (e.g. codec was never started, or is in an invalid state).
     */
    private fun releaseCodecSafely() {
        val codec = mediaCodec ?: return
        mediaCodec = null
        inputSurface = null
        try { codec.stop() }    catch (_: Exception) {}
        try { codec.release() } catch (_: Exception) {}
    }
}

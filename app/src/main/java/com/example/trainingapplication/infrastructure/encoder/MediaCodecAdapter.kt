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
    private val _encodedPackets = MutableSharedFlow<EncodedPacket>(extraBufferCapacity = 10)
    override val encodedPackets: Flow<EncodedPacket> = _encodedPackets.asSharedFlow()

    override fun configure(config: EncoderConfig) {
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
        mediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { codec ->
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
                    val buffer = codec.getOutputBuffer(index) ?: return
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
        }
    }

    override fun start() {
        mediaCodec?.start()
    }

    override fun stop() {
        mediaCodec?.stop()
        mediaCodec?.release()
        mediaCodec = null
    }

    // With Surface-based encoding, frames flow in via createInputSurface()
    override fun queueFrame(frame: VideoFrame) {}

    fun createInputSurface(): Surface? = mediaCodec?.createInputSurface()
}

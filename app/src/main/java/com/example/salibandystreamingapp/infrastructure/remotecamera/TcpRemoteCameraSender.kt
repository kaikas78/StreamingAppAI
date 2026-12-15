package com.example.salibandystreamingapp.infrastructure.remotecamera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraInfo
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.panorama.VideoLinkProtocol
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraSenderPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PanoTx"

/**
 * Camera-phone end of the two-phone link (see [VideoLinkProtocol]).
 *
 * Camera → [prepare]'s encoder input surface → MediaCodec H.264 (1 s GOP) →
 * bounded queue → TCP to the main phone. If the connection drops, it retries every
 * 2 s until [stop]. If the network can't keep up, the queue is flushed and the
 * stream restarts from the next keyframe, so it never builds up delay.
 */
@Singleton
class TcpRemoteCameraSender @Inject constructor() : RemoteCameraSenderPort {

    private class Msg(val type: Int, val flags: Int, val ptsUs: Long, val data: ByteArray)

    private val _state = MutableStateFlow(RemoteCameraState.IDLE)
    override val state: StateFlow<RemoteCameraState> = _state.asStateFlow()

    private val codecThread = HandlerThread("PanoTxCodec").also { it.start() }
    private val codecHandler = Handler(codecThread.looper)

    @Volatile private var codec: MediaCodec? = null
    @Volatile private var csd: Pair<ByteArray, ByteArray>? = null

    private val queue = LinkedBlockingQueue<Msg>(90)
    @Volatile private var running = false
    @Volatile private var connected = false
    @Volatile private var needKeyFrame = true
    @Volatile private var socket: Socket? = null
    private var netThread: Thread? = null

    override fun prepare(width: Int, height: Int, bitrateBps: Int, frameRate: Int): Surface {
        releaseCodec()
        csd = null
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_OPERATING_RATE, frameRate)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                val s = format.getByteBuffer("csd-0") ?: return
                val p = format.getByteBuffer("csd-1") ?: return
                val pair = ByteArray(s.remaining()).also { s.get(it) } to ByteArray(p.remaining()).also { p.get(it) }
                csd = pair
                if (connected) queue.offer(Msg(VideoLinkProtocol.TYPE_CONFIG, 0, 0, VideoLinkProtocol.encodeConfig(pair.first, pair.second)))
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                try {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 || info.size <= 0 || !connected) return
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    if (needKeyFrame && !key) return
                    val buf = codec.getOutputBuffer(index) ?: return
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val data = ByteArray(info.size).also { buf.get(it) }
                    needKeyFrame = false
                    val flags = if (key) VideoLinkProtocol.FLAG_KEYFRAME else 0
                    if (!queue.offer(Msg(VideoLinkProtocol.TYPE_VIDEO, flags, info.presentationTimeUs, data))) {
                        // Network can't keep up: drop the backlog, restart from a fresh keyframe.
                        queue.clear()
                        needKeyFrame = true
                        requestKeyFrame()
                    }
                } finally {
                    runCatching { codec.releaseOutputBuffer(index, false) }
                }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.e(TAG, "Encoder error", e)
                _state.value = RemoteCameraState.ERROR
            }
        }, codecHandler)
        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = c.createInputSurface()
        c.start()
        codec = c
        return surface
    }

    override fun connect(host: String, port: Int, info: RemoteCameraInfo) {
        stopNetwork()
        running = true
        netThread = Thread({ netLoop(host, port, info) }, "PanoTxNet").also { it.start() }
    }

    override fun stop() {
        stopNetwork()
        releaseCodec()
        _state.value = RemoteCameraState.IDLE
    }

    // ── network thread ────────────────────────────────────────────────────

    private fun netLoop(host: String, port: Int, info: RemoteCameraInfo) {
        while (running) {
            _state.value = RemoteCameraState.WAITING
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.sendBufferSize = 512 * 1024
                s.connect(InetSocketAddress(host, port), 3_000)
                socket = s
                val out = BufferedOutputStream(s.getOutputStream(), 256 * 1024)
                out.write(VideoLinkProtocol.HELLO)
                writeMsg(out, Msg(VideoLinkProtocol.TYPE_META, 0, 0, VideoLinkProtocol.encodeInfo(info)))
                csd?.let { (sps, pps) ->
                    writeMsg(out, Msg(VideoLinkProtocol.TYPE_CONFIG, 0, 0, VideoLinkProtocol.encodeConfig(sps, pps)))
                }
                out.flush()

                queue.clear()
                needKeyFrame = true
                connected = true
                _state.value = RemoteCameraState.CONNECTED
                requestKeyFrame()
                startKeyFrameRequestReader(s)

                while (running) {
                    val m = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    writeMsg(out, m)
                    if (queue.isEmpty()) out.flush()
                }
            } catch (e: IOException) {
                if (running) Log.w(TAG, "Link to $host:$port failed: ${e.message}")
            } catch (e: InterruptedException) {
                // stop() interrupted us
            } finally {
                connected = false
                socket = null
                runCatching { s.close() }
            }
            if (running) {
                _state.value = RemoteCameraState.WAITING
                try { Thread.sleep(2_000) } catch (_: InterruptedException) { }
            }
        }
    }

    /** The main phone writes 'K' when it needs an IDR (on connect, after a decoder hiccup). */
    private fun startKeyFrameRequestReader(s: Socket) {
        Thread({
            try {
                val input = s.getInputStream()
                while (running) {
                    val b = input.read()
                    if (b < 0) break
                    if (b == VideoLinkProtocol.REQUEST_KEYFRAME) {
                        needKeyFrame = true
                        requestKeyFrame()
                    }
                }
            } catch (_: IOException) { }
        }, "PanoTxReader").apply { isDaemon = true }.start()
    }

    private fun writeMsg(out: OutputStream, m: Msg) {
        out.write(VideoLinkProtocol.encodeHeader(m.type, m.flags, m.ptsUs, m.data.size))
        out.write(m.data)
    }

    private fun requestKeyFrame() {
        val c = codec ?: return
        runCatching {
            c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    private fun stopNetwork() {
        running = false
        connected = false
        runCatching { socket?.close() }
        netThread?.let { t ->
            t.interrupt()
            runCatching { t.join(1_500) }
        }
        netThread = null
        queue.clear()
    }

    private fun releaseCodec() {
        val c = codec ?: return
        codec = null
        runCatching { c.stop() }
        runCatching { c.release() }
    }
}

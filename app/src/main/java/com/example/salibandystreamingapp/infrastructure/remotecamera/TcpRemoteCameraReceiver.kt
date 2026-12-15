package com.example.salibandystreamingapp.infrastructure.remotecamera

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Surface
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraInfo
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.panorama.VideoLinkProtocol
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraReceiverPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PanoRx"

/**
 * Main-phone end of the two-phone link (see [VideoLinkProtocol]).
 *
 * Listens on a TCP port, accepts one camera phone at a time, and decodes its
 * H.264 straight into [start]'s output surface (the compositor's remote
 * SurfaceTexture) with a hardware MediaCodec decoder. Frames are rendered the
 * moment they're decoded, for the lowest latency.
 *
 * All socket and codec work happens on one dedicated thread, so the decoder is
 * never touched concurrently except through [stop], which only closes sockets and
 * lets that thread clean up.
 */
@Singleton
class TcpRemoteCameraReceiver @Inject constructor() : RemoteCameraReceiverPort {

    private val _state = MutableStateFlow(RemoteCameraState.IDLE)
    override val state: StateFlow<RemoteCameraState> = _state.asStateFlow()

    private val _info = MutableStateFlow<RemoteCameraInfo?>(null)
    override val remoteInfo: StateFlow<RemoteCameraInfo?> = _info.asStateFlow()

    @Volatile private var running = false
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private var thread: Thread? = null

    // Owned by the receiver thread.
    private var output: Surface? = null
    private var decoder: MediaCodec? = null

    override fun start(port: Int, output: Surface) {
        stop()
        this.output = output
        running = true
        _state.value = RemoteCameraState.WAITING
        thread = Thread({ acceptLoop(port) }, "PanoRx").also { it.start() }
    }

    override fun stop() {
        running = false
        runCatching { client?.close() }
        runCatching { serverSocket?.close() }
        thread?.let { t -> runCatching { t.join(1_500) } }
        thread = null
        // In case the thread didn't get to it (join timed out), release here.
        releaseDecoder()
        _info.value = null
        _state.value = RemoteCameraState.IDLE
    }

    override fun localAddresses(): List<String> = NetworkAddresses.localIpv4()

    // ── receiver thread ───────────────────────────────────────────────────

    private fun acceptLoop(port: Int) {
        try {
            val ss = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
            }
            serverSocket = ss
            while (running) {
                val s = try { ss.accept() } catch (e: IOException) {
                    if (!running) break else continue
                }
                client = s
                try {
                    handleClient(s)
                } catch (e: Exception) {
                    if (running) Log.w(TAG, "Camera phone link ended: ${e.message}")
                } finally {
                    runCatching { s.close() }
                    client = null
                    releaseDecoder()
                    _info.value = null
                    if (running) _state.value = RemoteCameraState.WAITING
                }
            }
        } catch (e: Exception) {
            if (running) {
                Log.e(TAG, "Receiver failed", e)
                _state.value = RemoteCameraState.ERROR
            }
        } finally {
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
    }

    private fun handleClient(s: Socket) {
        s.tcpNoDelay = true
        s.soTimeout = 5_000   // no data for 5 s = dead link (sender pushes ~30 msgs/s)
        val input = DataInputStream(BufferedInputStream(s.getInputStream(), 256 * 1024))
        val out = s.getOutputStream()

        val hello = ByteArray(VideoLinkProtocol.HELLO.size)
        input.readFully(hello)
        if (!VideoLinkProtocol.isValidHello(hello)) throw IOException("not a panorama camera phone")
        Log.i(TAG, "Camera phone connected from ${s.inetAddress?.hostAddress}")
        _state.value = RemoteCameraState.CONNECTED
        requestKeyFrame(out)

        val header = ByteArray(VideoLinkProtocol.HEADER_SIZE)
        var payload = ByteArray(512 * 1024)
        var waitingForKey = true

        while (running) {
            input.readFully(header)
            val h = VideoLinkProtocol.decodeHeader(header)
            if (payload.size < h.length) payload = ByteArray(h.length)
            input.readFully(payload, 0, h.length)

            when (h.type) {
                VideoLinkProtocol.TYPE_META ->
                    VideoLinkProtocol.decodeInfo(payload.copyOf(h.length))?.let { _info.value = it }

                VideoLinkProtocol.TYPE_CONFIG ->
                    VideoLinkProtocol.decodeConfig(payload.copyOf(h.length))?.let { (sps, pps) ->
                        configureDecoder(sps, pps)
                        waitingForKey = true
                        requestKeyFrame(out)
                    }

                VideoLinkProtocol.TYPE_VIDEO -> {
                    val dec = decoder ?: continue
                    if (waitingForKey && !h.isKeyFrame) continue
                    waitingForKey = false
                    if (!feed(dec, payload, h.length, h.ptsUs, h.isKeyFrame)) {
                        waitingForKey = true
                        requestKeyFrame(out)
                    }
                    drain()
                }
            }
        }
    }

    private fun configureDecoder(sps: ByteArray, pps: ByteArray) {
        releaseDecoder()
        val surface = output ?: return
        val info = _info.value
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC, info?.width ?: 1920, info?.height ?: 1080
        ).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(sps))
            setByteBuffer("csd-1", ByteBuffer.wrap(pps))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        try {
            val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, surface, null, 0)
            codec.start()
            decoder = codec
        } catch (e: Exception) {
            Log.e(TAG, "Decoder configure failed", e)
            releaseDecoder()
        }
    }

    /** Queues one access unit; false if the decoder couldn't take it (caller re-syncs on a keyframe). */
    private fun feed(dec: MediaCodec, data: ByteArray, len: Int, ptsUs: Long, key: Boolean): Boolean = try {
        val idx = dec.dequeueInputBuffer(20_000)
        if (idx < 0) {
            false
        } else {
            val buf = dec.getInputBuffer(idx)
            if (buf == null || buf.capacity() < len) {
                dec.queueInputBuffer(idx, 0, 0, ptsUs, 0)
                false
            } else {
                buf.clear()
                buf.put(data, 0, len)
                dec.queueInputBuffer(idx, 0, len, ptsUs, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                true
            }
        }
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Decoder rejected input, will re-sync: ${e.message}")
        false
    }

    private fun drain() {
        val dec = decoder ?: return
        val info = MediaCodec.BufferInfo()
        try {
            repeat(8) {
                val idx = dec.dequeueOutputBuffer(info, 0)
                when {
                    idx >= 0 -> dec.releaseOutputBuffer(idx, true)
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    else -> Unit   // format / buffers changed — keep draining
                }
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Decoder drain failed: ${e.message}")
        }
    }

    private fun requestKeyFrame(out: OutputStream) {
        runCatching {
            out.write(VideoLinkProtocol.REQUEST_KEYFRAME)
            out.flush()
        }
    }

    @Synchronized
    private fun releaseDecoder() {
        val d = decoder ?: return
        decoder = null
        runCatching { d.stop() }
        runCatching { d.release() }
    }
}

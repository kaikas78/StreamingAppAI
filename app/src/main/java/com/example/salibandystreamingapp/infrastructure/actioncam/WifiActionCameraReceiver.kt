package com.example.salibandystreamingapp.infrastructure.actioncam

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.port.outbound.ActionCameraReceiverPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ActionCamRx"

/**
 * Live view from an action camera over the camera's own WiFi hotspot, rendered into
 * the compositor's remote-slot surface.
 *
 * The phone joins the camera's WiFi, which has no internet. Android then keeps mobile
 * data as the default network (so the YouTube stream keeps going) and every camera
 * socket here is created with that WiFi [Network]'s socket factory, so it really goes
 * to the camera.
 *
 * Cheap action cameras differ: most Novatek-based ones (the usual chip) serve RTSP
 * at rtsp://<camera>/xxx.mov and/or MJPEG at http://<camera>:8192 once their live view
 * is started with an HTTP command; HiSilicon-based ones use rtsp://<camera>:554/livestream/12.
 * With a blank URL the camera's address (the WiFi gateway) is found and these are
 * tried in turn. RTSP is played with Media3 forcing RTP-over-TCP (UDP sockets could not
 * be pinned to the camera's WiFi). Some cameras only speak their app's private
 * protocol; then use HDMI instead.
 */
@Singleton
class WifiActionCameraReceiver @Inject constructor(
    @ApplicationContext private val context: Context,
) : ActionCameraReceiverPort {

    private val _state = MutableStateFlow(RemoteCameraState.IDLE)
    override val state: StateFlow<RemoteCameraState> = _state.asStateFlow()
    private val _url = MutableStateFlow<String?>(null)
    override val activeUrl: StateFlow<String?> = _url.asStateFlow()
    private val _status = MutableStateFlow<String?>(null)
    override val status: StateFlow<String?> = _status.asStateFlow()

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private var thread: Thread? = null
    private var playerThread: HandlerThread? = null

    /** A surface once drawn on with a Canvas can't be handed to a decoder (and vice versa). */
    private var surfaceProtocol: String? = null

    override fun start(url: String, output: Surface) {
        stop()
        running = true
        surfaceProtocol = null
        _state.value = RemoteCameraState.WAITING
        _status.value = "Looking for the action camera's WiFi…"
        thread = Thread({ loop(url.trim(), output) }, TAG).also { it.start() }
    }

    override fun stop() {
        running = false
        runCatching { socket?.close() }
        thread?.let { runCatching { it.join(3_000) } }
        thread = null
        playerThread?.quitSafely()
        playerThread = null
        _state.value = RemoteCameraState.IDLE
        _url.value = null
        _status.value = null
    }

    // ── worker thread ─────────────────────────────────────────────────────

    private fun loop(url: String, output: Surface) {
        while (running) {
            try {
                val net = wifiNetwork()
                if (net == null) {
                    _state.value = RemoteCameraState.WAITING
                    _status.value = "Connect this phone to the action camera's WiFi (Settings → WiFi)."
                    sleep(2_000); continue
                }
                val host = gateway(net) ?: "192.168.1.254"
                _status.value = "Camera WiFi found ($host) — starting live view…"
                wakeNovatek(net, host)
                val candidates = (if (url.isNotBlank()) listOf(url) else candidateUrls(host))
                    .filter { surfaceProtocol == null || it.startsWith(surfaceProtocol!!) }
                val found = candidates.firstOrNull { running && probe(net, it) }
                if (found == null) {
                    _state.value = RemoteCameraState.ERROR
                    _status.value = if (url.isNotBlank()) "No picture from $url — check the address."
                    else "No live view found at $host. Start the camera's WiFi app mode, or type the stream URL."
                    sleep(3_000); continue
                }
                _url.value = found
                _status.value = "Receiving $found"
                if (found.startsWith("rtsp")) playRtsp(net, found, output) else playMjpeg(net, found, output)
                if (running) {
                    _state.value = RemoteCameraState.WAITING
                    _status.value = "Picture lost — reconnecting…"
                    sleep(1_000)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Action camera loop", e)
                if (running) { _state.value = RemoteCameraState.ERROR; sleep(2_000) }
            }
        }
    }

    @Suppress("DEPRECATION")   // allNetworks: still the simplest way to find a non-default network
    private fun wifiNetwork(): Network? = cm.allNetworks.firstOrNull {
        cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    /** The camera is the WiFi's gateway. */
    private fun gateway(net: Network): String? {
        val lp = cm.getLinkProperties(net) ?: return null
        lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress?.let { return it }
        if (android.os.Build.VERSION.SDK_INT >= 30) lp.dhcpServerAddress?.hostAddress?.let { return it }
        return null
    }

    private fun candidateUrls(h: String) = listOf(
        "rtsp://$h/xxx.mov",               // Novatek
        "rtsp://$h/",                      // Novatek (newer), many others
        "rtsp://$h:554/livestream/12",     // HiSilicon
        "rtsp://$h:554/livestream/11",
        "rtsp://$h/live",
        "rtsp://$h:554/stream1",
        "http://$h:8192/",                 // Novatek MJPEG
        "http://$h:8080/?action=stream",   // mjpg-streamer style
    )

    /**
     * Novatek cameras need "video mode" + "live view on" before they stream. Only sent if
     * the camera answers the Novatek heartbeat, so other cameras get no stray commands.
     */
    private fun wakeNovatek(net: Network, host: String) {
        val hb = httpGet(net, host, 80, "/?custom=1&cmd=3016", 1_500) ?: return
        if (!hb.first.contains(" 200") || !hb.second.contains("<Function>")) return
        httpGet(net, host, 80, "/?custom=1&cmd=3001&par=1", 2_000)   // movie mode
        httpGet(net, host, 80, "/?custom=1&cmd=2015&par=1", 4_000)   // live view on (returns when ready)
    }

    private fun probe(net: Network, url: String): Boolean = try {
        val u = URI(url)
        val host = u.host ?: return false
        if (url.startsWith("rtsp")) {
            val port = if (u.port > 0) u.port else 554
            openSocket(net, host, port, 1_500).use { s ->
                s.getOutputStream().write(
                    "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nAccept: application/sdp\r\nUser-Agent: StreamingAppAI\r\n\r\n".toByteArray()
                )
                val status = readLine(s.getInputStream())
                status.contains(" 200")
            }
        } else {
            val port = if (u.port > 0) u.port else 80
            val path = (u.rawPath?.ifBlank { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
            openSocket(net, host, port, 1_500).use { s ->
                s.getOutputStream().write("GET $path HTTP/1.0\r\nHost: $host\r\n\r\n".toByteArray())
                val inp = s.getInputStream()
                val status = readLine(inp)
                val headers = readHeaders(inp)
                status.contains(" 200") && (headers.contains("multipart") || headers.contains("image/jpeg"))
            }
        }
    } catch (e: Exception) {
        false
    }

    // ── RTSP (Media3) ─────────────────────────────────────────────────────

    private fun playRtsp(net: Network, url: String, output: Surface) {
        val ht = playerThread ?: HandlerThread("$TAG-player").also { it.start(); playerThread = it }
        val handler = Handler(ht.looper)
        val done = CountDownLatch(1)
        var player: ExoPlayer? = null
        handler.post {
            val p = ExoPlayer.Builder(context)
                .setLooper(ht.looper)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(300, 1_000, 150, 150).build())
                .build()
            player = p
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            p.volume = 0f
            p.setVideoSurface(output)
            p.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    surfaceProtocol = "rtsp"
                    _state.value = RemoteCameraState.CONNECTED
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) done.countDown()
                }
                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "RTSP error", error)
                    _status.value = "Stream error: ${error.errorCodeName}"
                    done.countDown()
                }
            })
            p.setMediaSource(
                RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .setSocketFactory(net.socketFactory)
                    .setTimeoutMs(6_000)
                    .createMediaSource(MediaItem.fromUri(url))
            )
            p.prepare()
            p.playWhenReady = true
        }
        while (running && !done.await(200, TimeUnit.MILLISECONDS)) { /* wait */ }
        val released = CountDownLatch(1)
        handler.post {
            runCatching { player?.clearVideoSurface(); player?.release() }
            released.countDown()
        }
        released.await(2, TimeUnit.SECONDS)
    }

    // ── MJPEG over HTTP ───────────────────────────────────────────────────

    private fun playMjpeg(net: Network, url: String, output: Surface) {
        val u = URI(url)
        val host = u.host ?: return
        val port = if (u.port > 0) u.port else 80
        val path = (u.rawPath?.ifBlank { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
        val s = openSocket(net, host, port, 2_000)
        socket = s
        s.use {
            s.soTimeout = 3_000
            s.getOutputStream().write("GET $path HTTP/1.0\r\nHost: $host\r\n\r\n".toByteArray())
            val inp = s.getInputStream().buffered(256 * 1024)
            readLine(inp); readHeaders(inp)
            val frame = ByteArrayOutputStream(512 * 1024)
            val opts = BitmapFactory.Options()
            var prev = -1
            var inJpeg = false
            while (running) {
                val b = inp.read()
                if (b < 0) break
                if (!inJpeg) {
                    if (prev == 0xFF && b == 0xD8) { inJpeg = true; frame.reset(); frame.write(0xFF); frame.write(0xD8) }
                } else {
                    frame.write(b)
                    if (prev == 0xFF && b == 0xD9) {
                        inJpeg = false
                        val bytes = frame.toByteArray()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { bmp ->
                            runCatching {
                                val c = output.lockHardwareCanvas()
                                try { c.drawBitmap(bmp, null, Rect(0, 0, c.width, c.height), null) }
                                finally { output.unlockCanvasAndPost(c) }
                                surfaceProtocol = "http"
                                _state.value = RemoteCameraState.CONNECTED
                            }
                            bmp.recycle()
                        }
                        if (frame.size() > 8 * 1024 * 1024) frame.reset()
                    }
                }
                prev = b
            }
        }
        socket = null
    }

    // ── tiny socket helpers (raw sockets on the camera's WiFi) ─────────────

    private fun openSocket(net: Network, host: String, port: Int, timeoutMs: Int): Socket {
        val s = net.socketFactory.createSocket()
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = timeoutMs.coerceAtLeast(2_000)
        return s
    }

    /** (status line, body) of a small HTTP GET, or null. */
    private fun httpGet(net: Network, host: String, port: Int, path: String, timeoutMs: Int): Pair<String, String>? = try {
        openSocket(net, host, port, timeoutMs).use { s ->
            s.soTimeout = timeoutMs
            s.getOutputStream().write("GET $path HTTP/1.0\r\nHost: $host\r\n\r\n".toByteArray())
            val inp = s.getInputStream()
            val status = readLine(inp)
            readHeaders(inp)
            val body = inp.readNBytesCompat(8_192)
            status to body
        }
    } catch (e: Exception) {
        null
    }

    private fun readLine(inp: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 4_096) {
            val c = inp.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }

    /** Reads header lines up to the blank line; returns them lower-cased. */
    private fun readHeaders(inp: InputStream): String {
        val sb = StringBuilder()
        repeat(64) {
            val line = readLine(inp)
            if (line.isEmpty()) return sb.toString()
            sb.append(line.lowercase()).append('\n')
        }
        return sb.toString()
    }

    private fun InputStream.readNBytesCompat(max: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1_024)
        while (out.size() < max) {
            val n = runCatching { read(buf) }.getOrDefault(-1)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun sleep(ms: Long) {
        var left = ms
        while (running && left > 0) { Thread.sleep(100); left -= 100 }
    }
}

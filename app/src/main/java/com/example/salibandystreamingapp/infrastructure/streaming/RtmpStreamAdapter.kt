package com.example.salibandystreamingapp.infrastructure.streaming

import android.content.Context
import android.media.MediaCodec
import android.util.Log
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.pedro.common.ConnectChecker
import com.pedro.rtmp.rtmp.RtmpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

private const val TAG = "RtmpStreamAdapter"

/**
 * Upper bound on how long [RtmpStreamAdapter] will drop delta frames while
 * waiting for the IDR requested after a replay handoff (see [RtmpStreamAdapter.armKeyFrameGate]).
 * [com.example.salibandystreamingapp.presentation.streaming.StreamingViewModel]
 * asks the encoder for a fresh key frame via requestKeyFrame() and expects it
 * within a couple of frames — but that request can silently fail (the
 * MediaCodec call is wrapped in a swallowed try/catch) or be ignored/delayed
 * by a hardware encoder that doesn't honor PARAMETER_KEY_REQUEST_SYNC_FRAME
 * promptly in surface-input mode, which some OEM encoders are known to do.
 * Without a timeout, that leaves [waitingForKeyFrame] stuck true forever —
 * every subsequent video packet gets silently dropped, so no more video ever
 * reaches YouTube even though the RTMP socket stays connected and the app UI
 * still reports the stream as Live, until YouTube's ingest eventually times
 * out the (video-less) broadcast. 1.5 s is comfortably inside the 2 s
 * KEY_FRAME_INTERVAL, so this timeout — a single visible glitch, one delta
 * frame let through without its preceding key frame — always resolves the
 * gate before the "wait for a natural key frame" fallback even matters.
 */
private const val KEY_FRAME_WAIT_TIMEOUT_MS = 1_500L

class RtmpStreamAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : StreamPublisherPort {

    private val _connectionStatus = MutableStateFlow<StreamStatus>(StreamStatus.Idle)
    override val connectionStatus: Flow<StreamStatus> = _connectionStatus.asStateFlow()

    private var retryCount = 0
    @Volatile private var connected = false

    /**
     * A fresh [RtmpClient] per connection attempt, tagged with a generation
     * number.
     *
     * Pedro's client does blocking socket I/O that cannot be cancelled: when a
     * reconnect attempt has to be abandoned (the timeout watchdog in
     * StreamingViewModel.scheduleReconnect()), the thread running its
     * connect() can still be parked inside the TCP handshake long after the
     * app has given up and moved on — for as long as the OS takes to fail the
     * connection.
     *
     * Reusing one long-lived instance across attempts is what wedged the
     * publisher for good: the next connect(), or a disconnect() issued to
     * "reset" it, would then run concurrently with that stuck call on the same
     * object. And because the instance used to live for the whole app process,
     * once wedged it stayed wedged — which is why even a manual Stop Stream +
     * Go Live eventually stopped recovering and only killing the app did.
     *
     * With one instance per attempt, an abandoned client is simply garbage:
     * [activeGeneration] is the only generation whose callbacks may touch this
     * adapter's state, so its late callbacks (including a late success) are
     * ignored, and it is torn down on a throwaway thread so a stuck teardown
     * can't block the new attempt either. A brand-new instance is also never
     * in a dirty half-connected state, so no pre-connect reset is needed —
     * which removes the disconnect()-before-connect() hack that broke the
     * first connection, and then the manual restart, in earlier attempts at
     * this bug.
     */
    private val generationCounter = AtomicInteger(0)
    @Volatile private var activeGeneration = 0
    @Volatile private var activeClient: RtmpClient? = null

    /**
     * Set to true whenever we (re-)connect so that delta frames are dropped
     * until the first IDR (key) frame arrives. YouTube requires the first
     * video data after the AVC sequence header to be a key frame; sending a
     * delta frame first causes the stream to appear dead in the channel.
     */
    @Volatile private var waitingForKeyFrame = false
    /** Wall-clock time [waitingForKeyFrame] was last set true — see [KEY_FRAME_WAIT_TIMEOUT_MS]. */
    @Volatile private var keyFrameGateArmedAtMs = 0L

    /**
     * Cached SPS and PPS from the encoder's output-format-changed event.
     * Stored here so they can be (re-)sent to the RTMP client every time a
     * connection is successfully established, regardless of when the encoder
     * emits them relative to the RTMP handshake.
     */
    @Volatile private var cachedSps: ByteArray? = null
    @Volatile private var cachedPps: ByteArray? = null

    /**
     * Cached AAC audio parameters. YouTube requires a valid audio track —
     * without one the RTMP connection is accepted but the stream never appears
     * on the channel. Stored so they can be (re-)sent after every reconnect.
     */
    @Volatile private var cachedSampleRate: Int?     = null
    @Volatile private var cachedIsStereo  : Boolean? = null

    /**
     * Builds the [ConnectChecker] for one client generation. Every callback
     * first checks that its generation is still the active one: an abandoned
     * attempt (see [activeClient]) can call back at any time, and must never
     * overwrite the state of the attempt that replaced it.
     */
    private fun connectCheckerFor(generation: Int): ConnectChecker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            if (generation != activeGeneration) return
            _connectionStatus.value = StreamStatus.Connecting
        }

        override fun onConnectionSuccess() {
            if (generation != activeGeneration) return
            val client = activeClient ?: return
            connected = true
            waitingForKeyFrame   = true   // require an IDR before sending video
            keyFrameGateArmedAtMs = System.currentTimeMillis()
            retryCount = 0
            // Re-send the AVC decoder-configuration record now that the RTMP
            // publish stream is open. This must happen after onConnectionSuccess,
            // not when the encoder first emits the format change, because the
            // RTMP handshake may not have completed at that earlier point — and
            // it matters even more now that every attempt uses a brand-new
            // client, which knows nothing about the codec until these cached
            // values are replayed into it.
            val sps = cachedSps
            val pps = cachedPps
            if (sps != null && pps != null) {
                client.setVideoInfo(ByteBuffer.wrap(sps), ByteBuffer.wrap(pps), null)
            }
            // Re-send AAC parameters. YouTube requires a valid audio track;
            // without one the stream is connected at the RTMP level but the
            // channel shows nothing.
            val sr     = cachedSampleRate
            val stereo = cachedIsStereo
            if (sr != null && stereo != null) {
                client.setAudioInfo(sr, stereo)
            }
            _connectionStatus.value = StreamStatus.Live
        }

        override fun onConnectionFailed(reason: String) {
            if (generation != activeGeneration) return
            connected = false
            waitingForKeyFrame = false
            retryCount++
            _connectionStatus.value = StreamStatus.Error(reason, retryCount)
        }

        override fun onNewBitrate(bitrate: Long) { /* telemetry — ignored for now */ }

        override fun onDisconnect() {
            if (generation != activeGeneration) return
            connected = false
            waitingForKeyFrame = false
            _connectionStatus.value = StreamStatus.Stopped
        }

        override fun onAuthError() {
            if (generation != activeGeneration) return
            connected = false
            waitingForKeyFrame = false
            _connectionStatus.value = StreamStatus.Error("Authentication failed", retryCount)
        }

        override fun onAuthSuccess() { /* authenticated — connection continues */ }
    }

    /**
     * Tear down an abandoned client without ever waiting for it. Its thread may
     * still be stuck inside a blocking connect(), in which case disconnect() on
     * that same instance can block just as long — and the whole point of giving
     * each attempt its own client is that the new attempt never has to wait for
     * the previous one to die.
     */
    private fun disposeOffThread(client: RtmpClient) {
        Thread { runCatching { client.disconnect() } }
            .apply { isDaemon = true }
            .start()
    }

    /**
     * Reusable [MediaCodec.BufferInfo] for [publish].
     *
     * [publish] is called on the video-encoder callback thread or the audio
     * encoding coroutine — both single-threaded — so sharing one instance is safe
     * and avoids allocating a new object for every encoded frame (~30/s video +
     * ~100/s audio = hundreds of short-lived objects per second without pooling).
     */
    private val publishBufferInfo = MediaCodec.BufferInfo()

    override suspend fun connect(target: RtmpTarget): Result<Unit> = withContext(Dispatchers.IO) {
        // Pedro's RtmpClient does its socket I/O synchronously on whatever
        // thread calls connect()/disconnect() — there's no internal dispatch of
        // its own. Reconnect attempts happen right after a network drop (e.g.
        // airplane mode), exactly when a TCP connect to an unreachable host can
        // block for a long time before the OS gives up. Dispatching to IO means
        // a stuck connect() only occupies an IO-pool thread, leaving Main — and
        // with it the reconnect timeout watchdog in
        // StreamingViewModel.scheduleReconnect() — free to abandon this attempt
        // and schedule the next one.
        val generation = generationCounter.incrementAndGet()
        val abandoned  = activeClient
        val client     = RtmpClient(connectCheckerFor(generation))

        // Publish the new generation BEFORE connecting: from here on only this
        // client's callbacks count (see connectCheckerFor()), so anything the
        // previous attempt reports late is ignored rather than racing this one.
        activeGeneration = generation
        activeClient     = client

        // Dispose of whatever the previous attempt left behind — off-thread,
        // never waited on. See disposeOffThread().
        if (abandoned != null) disposeOffThread(abandoned)

        try {
            client.connect("${target.url}/${target.streamKey}")
            Result.success(Unit)
        } catch (e: Exception) {
            if (generation == activeGeneration) {
                _connectionStatus.value =
                    StreamStatus.Error(e.message ?: "Connection failed", retryCount)
            }
            Result.failure(e)
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        // Invalidate the current generation first, so nothing this teardown
        // stirs up can report back as though a connection were still live.
        activeGeneration = generationCounter.incrementAndGet()
        val client = activeClient
        activeClient = null
        // Off-thread, like every other teardown: Stop Stream must never hang
        // because the client it is tearing down is wedged.
        if (client != null) disposeOffThread(client)
        connected          = false
        waitingForKeyFrame = false
        retryCount         = 0
        // Clear cached codec parameters so a subsequent fresh session does not send
        // the previous session's AVC sequence header to YouTube in onConnectionSuccess().
        // A mismatched SPS/PPS causes YouTube to fail to decode the new stream even
        // though the RTMP connection succeeds — the broadcast never appears on the channel.
        // Do NOT clear these inside onDisconnect()/onConnectionFailed() because those
        // fire during auto-reconnect where the encoder keeps running and the cached
        // parameters are still valid.
        cachedSps        = null
        cachedPps        = null
        cachedSampleRate = null
        cachedIsStereo   = null
        _connectionStatus.value = StreamStatus.Stopped
    }

    override suspend fun abortStuckConnection() = withContext(Dispatchers.IO) {
        // Abandon the stuck attempt WITHOUT calling into its client from this
        // thread: it may be parked inside a blocking connect() right now, and
        // reaching into it concurrently is precisely what used to wedge the
        // publisher permanently. Bumping the generation is enough to neutralise
        // it — its callbacks become no-ops, and the next connect() picks the
        // instance up as `abandoned` and disposes of it off-thread there.
        activeGeneration = generationCounter.incrementAndGet()
        // Deliberately does NOT touch cachedSps/cachedPps/cachedSampleRate/
        // cachedIsStereo. See this method's KDoc in StreamPublisherPort: it
        // runs mid-retry-loop while the encoder keeps producing frames, and
        // clearing the cache here (as the public disconnect() does, correctly,
        // for a real stop) would silently strip every later reconnect of its
        // video/audio decoder config for the rest of the session — even once
        // the RTMP handshake itself starts succeeding again.
        connected          = false
        waitingForKeyFrame = false
        retryCount++
        _connectionStatus.value =
            StreamStatus.Error("Reconnect attempt timed out — retrying.", retryCount)
    }

    /**
     * Cache the H.264 SPS + PPS so they can be forwarded to the RTMP client
     * at the right moment (after [onConnectionSuccess]). If the connection is
     * already live when this is called — e.g. on a codec reconfiguration —
     * the values are sent immediately and the key-frame gate is re-armed.
     */
    override fun setVideoInfo(sps: ByteArray, pps: ByteArray) {
        cachedSps = sps
        cachedPps = pps
        val client = activeClient
        if (connected && client != null) {
            try {
                client.setVideoInfo(ByteBuffer.wrap(sps), ByteBuffer.wrap(pps), null)
                waitingForKeyFrame   = true   // re-arm: next video packet must be a key frame
                keyFrameGateArmedAtMs = System.currentTimeMillis()
            } catch (e: Exception) {
                // Same reasoning as publish()'s catch — this runs inside a Flow
                // collector in StreamingViewModel that would otherwise die for good.
                Log.w(TAG, "setVideoInfo() failed (${e.message}) — treating the connection as dropped", e)
                connected = false
                _connectionStatus.value = StreamStatus.Error(e.message ?: "setVideoInfo failed", retryCount)
            }
        }
        // If not yet connected, the values will be sent inside onConnectionSuccess.
    }

    /**
     * Cache the AAC audio parameters and forward them to the RTMP client.
     * If the connection is already live the values are sent immediately;
     * otherwise they will be sent inside [onConnectionSuccess].
     */
    override fun setAudioInfo(sampleRate: Int, isStereo: Boolean) {
        cachedSampleRate = sampleRate
        cachedIsStereo   = isStereo
        val client = activeClient
        if (connected && client != null) {
            try {
                client.setAudioInfo(sampleRate, isStereo)
            } catch (e: Exception) {
                Log.w(TAG, "setAudioInfo() failed (${e.message}) — treating the connection as dropped", e)
                connected = false
                _connectionStatus.value = StreamStatus.Error(e.message ?: "setAudioInfo failed", retryCount)
            }
        }
    }

    /**
     * Re-arm the key-frame gate so delta frames are dropped until the next IDR.
     * Used when resuming live video after a replay so YouTube always receives a
     * decodeable frame first — without waiting for the next natural key-frame.
     */
    override fun armKeyFrameGate() {
        if (connected) {
            waitingForKeyFrame   = true
            keyFrameGateArmedAtMs = System.currentTimeMillis()
        }
    }

    override fun publish(packet: EncodedPacket) {
        if (!connected) return
        val client = activeClient ?: return

        // YouTube requires the very first video packet after the AVC sequence
        // header to be an IDR (key) frame. Drop delta frames until we see one —
        // but only for up to KEY_FRAME_WAIT_TIMEOUT_MS. The requested IDR can
        // fail to arrive at all (see the comment on KEY_FRAME_WAIT_TIMEOUT_MS);
        // without this timeout that drops every video packet forever, which is
        // far worse than the single visible glitch of letting one delta frame
        // through without its key frame.
        if (packet.isVideo && waitingForKeyFrame) {
            val gateOpenMs = System.currentTimeMillis() - keyFrameGateArmedAtMs
            if (!packet.isKeyFrame && gateOpenMs < KEY_FRAME_WAIT_TIMEOUT_MS) return
            if (!packet.isKeyFrame) {
                Log.w(TAG, "Key-frame gate timed out after ${gateOpenMs}ms — the requested IDR " +
                    "never arrived (encoder didn't honor the sync-frame request in time). " +
                    "Letting a delta frame through so the stream doesn't go video-dark.")
            }
            waitingForKeyFrame = false
        }

        // Reuse the pre-allocated BufferInfo and wrap packet.data without copying.
        // ByteBuffer.wrap() is a zero-copy view; BufferInfo is reused to eliminate
        // per-frame object allocation at 30 fps video + ~100 fps audio.
        val buffer = ByteBuffer.wrap(packet.data)
        publishBufferInfo.offset             = 0
        publishBufferInfo.size               = packet.data.size
        publishBufferInfo.presentationTimeUs = packet.timestampUs
        publishBufferInfo.flags              = if (packet.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0

        try {
            if (packet.isVideo) {
                client.sendVideo(buffer, publishBufferInfo)
            } else {
                client.sendAudio(buffer, publishBufferInfo)
            }
        } catch (e: Exception) {
            Log.w(TAG, "publish() failed (${e.message}) — treating the connection as dropped " +
                "so the reconnect loop starts immediately, without waiting on a callback that " +
                "may be delayed or may never arrive for this kind of failure", e)
            connected          = false
            waitingForKeyFrame = false
            _connectionStatus.value = StreamStatus.Error(e.message ?: "Publish failed", retryCount)
        }
    }
}

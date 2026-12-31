package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.opengl.EGL14
import android.util.Log
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.ScoreboardState
import com.example.salibandystreamingapp.domain.panorama.AnalysisFrame
import com.example.salibandystreamingapp.domain.panorama.PanoramaGeometry
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import com.example.salibandystreamingapp.domain.panorama.VirtualCameraRect
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.PanoramaCompositorPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * OpenGL ES 2.0 overlay compositor.
 *
 * Pipeline (per camera frame):
 *   Camera2 → SurfaceTexture (OES texture in GL)
 *           → GL compositor: full-screen camera quad
 *                           + scoreboard quad (Bitmap → 2D texture)
 *                           + advertisement quad (Bitmap → 2D texture)
 *           → EGLWindowSurface backed by MediaCodec's input Surface
 *
 * All EGL / GL calls are confined to a single [HandlerThread] so no external
 * synchronisation is needed around the GL state.
 */
// @Singleton on the class (not just on the @Binds methods) so that BOTH
// OverlayRendererPort and PanoramaCompositorPort resolve to this one instance —
// two scoped @Binds for an unscoped class would give two separate compositors.
@Singleton
class OpenGlOverlayAdapter @Inject constructor(
    private val localAdRenderer: LocalAdRenderer,
    private val teamLogoLoader: TeamLogoLoader
) : OverlayRendererPort, PanoramaCompositorPort {

    // ── EGL ───────────────────────────────────────────────────────────────
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    // ── Camera OES input ──────────────────────────────────────────────────
    private var cameraOesTexId      = 0
    private var surfaceTexture      : SurfaceTexture? = null
    private var cameraInputSurface  : Surface? = null
    private val oesTexMatrix        = FloatArray(16)  // from SurfaceTexture.getTransformMatrix

    /**
     * Pre-computed rotation matrix for the OES (camera) quad geometry.
     *
     * We rotate the *quad vertices* rather than the texture coordinates so
     * that the fix is independent of the Y-flip already embedded in
     * [oesTexMatrix].  A CW rotation of the camera image requires rotating
     * the quad CCW (opposite direction) in NDC space.
     *
     * Built once in [doInitialize] from [videoRotationDegrees]; identity (no
     * rotation) by default.
     */
    private val oesGeoRotMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    // ── Overlay textures (2-D) ────────────────────────────────────────────
    private var scoreboardTexId     = 0
    private var adTexId             = 0
    private var goalBannerTexId     = 0
    private var penaltyBannerTexId  = 0
    private var replayTexId         = 0
    private var scoreboardUploaded  = false
    private var adUploaded          = false
    private var goalBannerUploaded  = false
    private var penaltyBannerUploaded = false
    private var replayUploaded      = false

    // ── GL programs + VBOs ────────────────────────────────────────────────
    private var oesProgram      = 0    // draws OES camera texture full-screen
    private var overlayProgram  = 0    // draws 2-D overlay quads
    private var fullscreenVbo   = 0
    private var scoreboardVbo   = 0
    private var adVbo           = 0
    private var goalBannerVbo   = 0
    private var penaltyBannerVbo = 0
    private var replayVbo       = 0

    // ── Cached GL attribute / uniform locations ───────────────────────────
    // glGetAttribLocation / glGetUniformLocation are called every frame if not
    // cached.  Querying them once after shader compilation and storing the
    // results here eliminates ~6 driver round-trips per rendered frame.
    private var oesPosLoc   = -1   // oesProgram  – aPosition
    private var oesTcLoc    = -1   // oesProgram  – aTexCoord
    private var oesMatLoc   = -1   // oesProgram  – uTexMatrix
    private var oesRotLoc   = -1   // oesProgram  – uRotMatrix
    private var oesSmpLoc   = -1   // oesProgram  – uTexture
    private var ovPosLoc    = -1   // overlayProgram – aPosition
    private var ovTcLoc     = -1   // overlayProgram – aTexCoord
    private var ovSmpLoc    = -1   // overlayProgram – uTexture

    /** Coroutine scope for IO-bound ad bitmap loading (avoids bare Thread). */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── Frame / overlay state  (GL-thread only) ───────────────────────────
    private var pendingScoreboardBitmap  : Bitmap? = null
    private var pendingAdBitmap          : Bitmap? = null
    private var pendingGoalBannerBitmap  : Bitmap? = null
    private var pendingPenaltyBannerBitmap : Bitmap? = null
    private var pendingReplayBitmap      : Bitmap? = null
    private var showScoreboard        = false
    private var showAd                = false
    private var showGoalBanner        = false
    private var showPenaltyBanner     = false
    private var showReplayIndicator   = false
    private var frameWidth            = 0
    private var frameHeight           = 0
    /** Last rotation passed to initialize()/updateVideoRotation(); panorama mode applies it in the shader. */
    private var videoRotationDeg      = 0

    // ── Panorama mode (GL-thread only unless noted) ──────────────────────
    // See specs/features/panorama-virtual-camera.md. Everything here is inert
    // until enablePanorama() and reset by doDisablePanorama() (also from release()).
    private var panoramaEnabled       = false
    private var panoParams            = PanoramaParams()
    private var vcRect                = VirtualCameraRect.FULL
    private var remoteOesTexId        = 0
    private var remoteSurfaceTexture  : SurfaceTexture? = null
    private var remoteInputSurface    : Surface? = null
    private val remoteTexMatrix       = FloatArray(16)
    @Volatile private var remoteFrameAvailable = false
    private var remoteHasFrame        = false
    private var remoteActive          = false
    private var panoProgram           = 0
    private var pnPosLoc = -1; private var pnTexMainLoc = -1; private var pnTexRemoteLoc = -1
    private var pnTexMatMainLoc = -1; private var pnTexMatRemoteLoc = -1
    private var pnRotMainLoc = -1; private var pnRotRemoteLoc = -1
    private var pnCamMainLoc = -1; private var pnCamRemoteLoc = -1
    private var pnRectLoc = -1; private var pnPanoLoc = -1; private var pnHasRemoteLoc = -1
    private var pnRemoteGainLoc = -1
    private var pnLensMainLoc     = -1
    private var pnLensRemoteLoc   = -1
    // Single-camera "upright snapshot" program for seam auto-alignment.
    private var camProgram = 0
    private var camPosLoc = -1; private var camTexLoc = -1; private var camTexMatLoc = -1; private var camRotLoc = -1
    // Analysis readback (full panorama, small) for the AI + mini-map.
    private var analysisFbo           = 0
    private var analysisTexId         = 0
    private var analysisW             = 0
    private var analysisH             = 0
    private var analysisBuffer        : ByteBuffer? = null
    private var frameCounter          = 0L
    private val _analysisFrames = MutableSharedFlow<AnalysisFrame>(
        extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val analysisFrames: SharedFlow<AnalysisFrame> = _analysisFrames.asSharedFlow()

    // ── Dedicated GL thread ───────────────────────────────────────────────
    private val glThread  = HandlerThread("GL-Overlay").also { it.start() }
    private val glHandler = Handler(glThread.looper)

    // Renderer helpers
    private val scoreboardRenderer  = ScoreboardRenderer()
    private val goalBannerRenderer  = GoalBannerRenderer()
    /** Re-created in [initialize] once the frame width is known — see penaltyBannerWidthFor. */
    @Volatile private var penaltyBannerRenderer = PenaltyBannerRenderer()

    // ── OverlayRendererPort ───────────────────────────────────────────────

    override fun initialize(outputSurface: Surface, width: Int, height: Int, videoRotationDegrees: Int) {
        frameWidth  = width
        penaltyBannerRenderer = PenaltyBannerRenderer(width = penaltyBannerWidthFor(width))
        frameHeight = height
        val latch = CountDownLatch(1)
        glHandler.post {
            runCatching { doInitialize(outputSurface, width, height, videoRotationDegrees) }
            latch.countDown()
        }
        latch.await()  // wait so the caller can immediately query getCameraInputSurface()
    }

    override fun updateVideoRotation(videoRotationDegrees: Int) {
        // Posted to the GL thread — renderOneFrame() reads oesGeoRotMatrix
        // there, so this never races a frame mid-draw. Same construction as
        // doInitialize() step 8.
        glHandler.post {
            videoRotationDeg = videoRotationDegrees
            Matrix.setIdentityM(oesGeoRotMatrix, 0)
            if (videoRotationDegrees != 0) {
                Matrix.rotateM(oesGeoRotMatrix, 0, videoRotationDegrees.toFloat(), 0f, 0f, 1f)
            }
        }
    }

    override fun getCameraInputSurface(): Surface =
        checkNotNull(cameraInputSurface) {
            "initialize() must be called before getCameraInputSurface()"
        }

    override fun updateScoreboard(state: ScoreboardState) {
        // Team logos are decoded off-thread and cached by TeamLogoLoader — this
        // call only ever reads whatever is already cached (non-blocking) and,
        // the first time a given logo URL/URI is seen, kicks off a background
        // decode for it. updateScoreboard() runs on the caller's thread (the
        // main thread, roughly once a second via the clock tick plus on score/
        // name changes) so it must never block on disk or network I/O itself.
        //
        // A logo that isn't cached yet on THIS call renders without it, and —
        // this is the important part — nothing else in the app is guaranteed
        // to call updateScoreboard() again soon: the periodic ~1s refresh only
        // runs while the game clock is actively running, so a stream started
        // before the clock is started could sit with no logo for a long time,
        // only fixed by the next unrelated scoreboard change (a team edit, a
        // score change, ...) happening to push a fresh frame. So once the
        // background decode finishes, kick a follow-up render of this exact
        // state ourselves rather than waiting for something else to trigger
        // one. The follow-up call finds the logo already cached, so it won't
        // recurse into another decode.
        val homeLogoUri = state.homeTeam.logoUri?.takeIf { it.isNotBlank() }
        val awayLogoUri = state.awayTeam.logoUri?.takeIf { it.isNotBlank() }

        val homeLogo = homeLogoUri?.let { teamLogoLoader.getCached(it) }
        val awayLogo = awayLogoUri?.let { teamLogoLoader.getCached(it) }

        if (homeLogoUri != null && !teamLogoLoader.isCached(homeLogoUri)) {
            ioScope.launch {
                if (teamLogoLoader.loadBitmap(homeLogoUri) != null) updateScoreboard(state)
            }
        }
        if (awayLogoUri != null && !teamLogoLoader.isCached(awayLogoUri)) {
            ioScope.launch {
                if (teamLogoLoader.loadBitmap(awayLogoUri) != null) updateScoreboard(state)
            }
        }

        val bitmap = scoreboardRenderer.render(state, homeLogo, awayLogo)   // cheap Bitmap draw, off GL thread is fine
        glHandler.post {
            pendingScoreboardBitmap?.recycle()
            pendingScoreboardBitmap = bitmap
            showScoreboard = true
        }
    }

    override fun updateGoalBanner(event: GoalEvent?, scoringTeamShortName: String?) {
        if (event == null) {
            glHandler.post { showGoalBanner = false }
            return
        }
        val bitmap = goalBannerRenderer.render(event, scoringTeamShortName)   // cheap Canvas draw, off-GL-thread is fine
        glHandler.post {
            pendingGoalBannerBitmap?.recycle()
            pendingGoalBannerBitmap = bitmap
            showGoalBanner = true
        }
    }

    override fun updatePenaltyBanner(event: PenaltyEvent?, penalizedTeamShortName: String?) {
        if (event == null) {
            glHandler.post { showPenaltyBanner = false }
            return
        }
        val bitmap = penaltyBannerRenderer.render(event, penalizedTeamShortName)   // cheap Canvas draw, off-GL-thread is fine
        glHandler.post {
            pendingPenaltyBannerBitmap?.recycle()
            pendingPenaltyBannerBitmap = bitmap
            showPenaltyBanner = true
        }
    }

    override fun updateAdvertisement(ad: Advertisement?) {
        if (ad == null) {
            glHandler.post { showAd = false }
            return
        }
        // Load on the shared IO thread pool; upload on the GL thread.
        ioScope.launch {
            val bitmap = localAdRenderer.loadBitmap(ad)
            glHandler.post {
                if (bitmap != null) {
                    pendingAdBitmap = bitmap   // LocalAdRenderer owns/caches the bitmap — don't recycle
                }
                showAd = (bitmap != null)
            }
        }
    }

    override fun updateReplayIndicator(visible: Boolean) {
        if (visible) {
            val bitmap = renderReplayBadge()
            glHandler.post {
                pendingReplayBitmap?.recycle()
                pendingReplayBitmap = bitmap
                showReplayIndicator = true
            }
        } else {
            glHandler.post { showReplayIndicator = false }
        }
    }

    /**
     * Move the scoreboard quad to a new position in the stream.
     *
     * [normX] / [normY] are top-left corner fractions of the phone screen (0..1).
     * We map them to stream pixel coordinates and rebuild the scoreboard VBO on
     * the GL thread, so the next rendered frame shows the scoreboard at the new
     * position. Safe to call at any time — silently ignored if not yet initialised.
     */
    override fun updateScoreboardPosition(normX: Float, normY: Float) {
        glHandler.post {
            if (frameWidth == 0 || frameHeight == 0) return@post   // not initialised yet
            val quadW  = 720
            val quadH  = 80
            // Map normalized top-left (screen space, y down) → stream pixel left / bottom
            // Stream pixel left: simple horizontal scaling
            val left   = (normX * frameWidth).roundToInt()
                .coerceIn(0, frameWidth - quadW)
            // OpenGL bottom-up: bottom = frameHeight - normY*frameHeight - quadH
            val bottom = (frameHeight - (normY * frameHeight).roundToInt() - quadH)
                .coerceIn(0, frameHeight - quadH)

            // Delete the old VBO and upload a new one with the updated position.
            if (scoreboardVbo != 0) {
                GLES20.glDeleteBuffers(1, intArrayOf(scoreboardVbo), 0)
                scoreboardVbo = 0
            }
            scoreboardVbo = uploadVbo(
                overlayRect(frameWidth, frameHeight, left, bottom, quadW, quadH)
            )
        }
    }

    /** Rendering is driven internally by the SurfaceTexture callback — this is a no-op. */
    override fun renderFrame(inputTexture: Int) = Unit

    // ── PanoramaCompositorPort ────────────────────────────────────────────

    override fun enablePanorama(params: PanoramaParams, remoteWidth: Int, remoteHeight: Int): Surface? {
        var result: Surface? = null
        val latch = CountDownLatch(1)
        glHandler.post {
            try {
                if (eglDisplay == EGL14.EGL_NO_DISPLAY) return@post   // initialize() not called
                if (!panoramaEnabled) {
                    doDisablePanorama()   // clear any half-built state from an earlier failed attempt
                    doEnablePanorama(remoteWidth, remoteHeight)
                }
                panoParams = params
                vcRect = PanoramaGeometry.fitRect(0.5f, 0.55f, 0.95f, params, frameAspect())
                ensureAnalysisTarget()
                panoramaEnabled = panoProgram != 0
                result = if (panoramaEnabled) remoteInputSurface else null
            } catch (e: Exception) {
                Log.e("OpenGlOverlay", "enablePanorama failed", e)
                doDisablePanorama()
            } finally {
                latch.countDown()
            }
        }
        latch.await(2, TimeUnit.SECONDS)
        return result
    }

    override fun updatePanoramaParams(params: PanoramaParams) {
        glHandler.post {
            panoParams = params
            if (panoramaEnabled) ensureAnalysisTarget()
        }
    }

    override fun setVirtualCamera(rect: VirtualCameraRect) {
        glHandler.post { vcRect = rect }
    }

    override fun setRemoteFeedActive(active: Boolean) {
        glHandler.post {
            remoteActive = active
            if (!active) remoteHasFrame = false
        }
    }

    override fun disablePanorama() {
        glHandler.post { doDisablePanorama() }
    }

    override suspend fun captureVirtualFrame(width: Int, height: Int): AnalysisFrame? =
        suspendCancellableCoroutine { cont ->
            glHandler.post {
                val r = try { doCaptureVirtualFrame(width, height) } catch (e: Exception) {
                    Log.e("OpenGlOverlay", "captureVirtualFrame failed", e); null
                }
                if (cont.isActive) cont.resume(r)
            }
        }

    override suspend fun captureCameraFrames(width: Int, height: Int): Pair<AnalysisFrame, AnalysisFrame>? =
        suspendCancellableCoroutine { cont ->
            glHandler.post {
                val r = try { doCaptureCameraFrames(width, height) } catch (e: Exception) {
                    Log.e("OpenGlOverlay", "captureCameraFrames failed", e); null
                }
                if (cont.isActive) cont.resume(r)
            }
        }

    override fun release() {
        // Post cleanup to the GL thread so all GL/EGL calls happen on the
        // correct thread and execute *before* the next initialize() call.
        //
        // IMPORTANT: we do NOT call glThread.quitSafely() here because this
        // adapter is a Singleton (bound with @Singleton in the DI module).
        // Quitting the HandlerThread permanently kills the looper; any
        // subsequent startStream() call would post to a dead looper, the
        // CountDownLatch in initialize() would never fire, and the coroutine
        // would hang — causing "stream does not start" on every second use.
        //
        // Since the GL thread must survive for the entire app lifetime we
        // simply clean up all GPU resources and reset every field to its
        // pre-initialize() state so doInitialize() can run cleanly next time.
        glHandler.post {
            // Panorama resources first, while the EGL context is still current.
            doDisablePanorama()
            surfaceTexture?.release()
            cameraInputSurface?.release()
            surfaceTexture     = null
            cameraInputSurface = null

            if (oesProgram    != 0) { GLES20.glDeleteProgram(oesProgram);    oesProgram    = 0 }
            if (overlayProgram != 0) { GLES20.glDeleteProgram(overlayProgram); overlayProgram = 0 }

            val texIds = intArrayOf(cameraOesTexId, scoreboardTexId, adTexId, goalBannerTexId, penaltyBannerTexId, replayTexId)
            if (texIds.any { it != 0 }) GLES20.glDeleteTextures(texIds.size, texIds, 0)
            cameraOesTexId = 0; scoreboardTexId = 0; adTexId = 0; goalBannerTexId = 0; penaltyBannerTexId = 0; replayTexId = 0

            val vboIds = intArrayOf(fullscreenVbo, scoreboardVbo, adVbo, goalBannerVbo, penaltyBannerVbo, replayVbo)
            if (vboIds.any { it != 0 }) GLES20.glDeleteBuffers(vboIds.size, vboIds, 0)
            fullscreenVbo = 0; scoreboardVbo = 0; adVbo = 0; goalBannerVbo = 0; penaltyBannerVbo = 0; replayVbo = 0

            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    eglDisplay, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (eglSurface != EGL14.EGL_NO_SURFACE)
                    EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT)
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE

            // Reset overlay state so the next initialize() starts clean
            scoreboardUploaded  = false
            adUploaded          = false
            goalBannerUploaded  = false
            penaltyBannerUploaded = false
            replayUploaded      = false
            showScoreboard      = false
            showAd              = false
            showGoalBanner      = false
            showPenaltyBanner   = false
            showReplayIndicator = false
            pendingScoreboardBitmap?.recycle(); pendingScoreboardBitmap = null
            // Clear the ad bitmap reference BEFORE releasing the cache so the
            // next renderOneFrame() call never touches a recycled bitmap.
            pendingAdBitmap = null
            pendingGoalBannerBitmap?.recycle(); pendingGoalBannerBitmap = null
            pendingPenaltyBannerBitmap?.recycle(); pendingPenaltyBannerBitmap = null
            pendingReplayBitmap?.recycle(); pendingReplayBitmap = null
            Matrix.setIdentityM(oesGeoRotMatrix, 0)
            frameWidth  = 0
            frameHeight = 0
            // Invalidate cached GL locations so doInitialize() re-queries them.
            oesPosLoc = -1; oesTcLoc = -1; oesMatLoc = -1; oesRotLoc = -1; oesSmpLoc = -1
            ovPosLoc  = -1; ovTcLoc  = -1; ovSmpLoc  = -1
            // Release the ad bitmap cache here, inside the GL-thread post, so it
            // runs strictly after pendingAdBitmap = null.  Calling it outside the
            // post (as before) created a race: the bitmap could be recycled while
            // a background load Thread had already obtained a reference to it and
            // was about to assign it to pendingAdBitmap, causing texImage2D to
            // operate on a recycled Bitmap and crash the GL thread.
            localAdRenderer.release()
            teamLogoLoader.release()
        }
    }

    // ── GL initialisation (runs on glThread) ──────────────────────────────

    private fun doInitialize(outputSurface: Surface, w: Int, h: Int, videoRotationDegrees: Int = 0) {
        // 1. EGL display + config
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        EGL14.eglInitialize(eglDisplay, IntArray(1), 0, IntArray(1), 0)

        val cfgAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE,        8,
            EGL14.EGL_GREEN_SIZE,      8,
            EGL14.EGL_BLUE_SIZE,       8,
            EGL14.EGL_ALPHA_SIZE,      8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs    = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, cfgAttribs, 0, configs, 0, 1, numConfigs, 0)

        // 2. EGL context (ES 2.0)
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(
            eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0
        )

        // 3. EGL window surface → backed by the encoder's input Surface
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay, configs[0], outputSurface, surfAttribs, 0
        )
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        // 4. OES texture for camera input
        val oesIds = IntArray(1)
        GLES20.glGenTextures(1, oesIds, 0)
        cameraOesTexId = oesIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraOesTexId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR
        )

        // 5. SurfaceTexture backed by the OES texture — Camera2 draws here
        val st = SurfaceTexture(cameraOesTexId)
        st.setDefaultBufferSize(w, h)
        // Fire the render callback on the GL thread so GL state is always current
        st.setOnFrameAvailableListener({ renderOneFrame() }, glHandler)
        surfaceTexture    = st
        cameraInputSurface = Surface(st)

        // 6. 2-D overlay textures (scoreboard + ad + goal banner + penalty banner + replay)
        val texIds = IntArray(5)
        GLES20.glGenTextures(5, texIds, 0)
        scoreboardTexId  = texIds[0]
        adTexId          = texIds[1]
        goalBannerTexId  = texIds[2]
        penaltyBannerTexId = texIds[3]
        replayTexId      = texIds[4]
        for (id in texIds) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,     GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,     GLES20.GL_CLAMP_TO_EDGE)
        }

        // 7. Compile shader programs and cache attribute / uniform locations.
        //    Querying locations every frame adds 6 driver calls at 30 fps.
        //    Caching them here makes renderOneFrame() zero-query.
        oesProgram     = buildProgram(OES_VERT,     OES_FRAG)
        overlayProgram = buildProgram(OVERLAY_VERT, OVERLAY_FRAG)

        oesPosLoc  = GLES20.glGetAttribLocation (oesProgram,     "aPosition")
        oesTcLoc   = GLES20.glGetAttribLocation (oesProgram,     "aTexCoord")
        oesMatLoc  = GLES20.glGetUniformLocation(oesProgram,     "uTexMatrix")
        oesRotLoc  = GLES20.glGetUniformLocation(oesProgram,     "uRotMatrix")
        oesSmpLoc  = GLES20.glGetUniformLocation(oesProgram,     "uTexture")
        ovPosLoc   = GLES20.glGetAttribLocation (overlayProgram, "aPosition")
        ovTcLoc    = GLES20.glGetAttribLocation (overlayProgram, "aTexCoord")
        ovSmpLoc   = GLES20.glGetUniformLocation(overlayProgram, "uTexture")

        // 8. Pre-compute the OES quad geometry rotation matrix.
        //    We rotate the *vertex positions* (not the texture coords) so the
        //    fix is independent of the Y-flip inside oesTexMatrix.
        //    A CW correction of N° means the quad rotates N° CCW in NDC, which
        //    in GL convention is a positive rotation around the Z axis.
        videoRotationDeg = videoRotationDegrees
        Matrix.setIdentityM(oesGeoRotMatrix, 0)
        if (videoRotationDegrees != 0) {
            // CCW rotation = positive angle in GL (right-hand rule, Z towards viewer)
            Matrix.rotateM(oesGeoRotMatrix, 0, videoRotationDegrees.toFloat(), 0f, 0f, 1f)
        }

        // 9. Upload geometry (x, y, u, v per vertex — TRIANGLE_STRIP)
        fullscreenVbo = uploadVbo(FULLSCREEN_QUAD)
        // Scoreboard: 720 × 80 px, horizontally centred, 20 px below the top edge.
        // In OpenGL's bottom-up coordinate system "bottom" = distance from the
        // bottom of the frame, so top-of-frame minus height minus margin:
        //   bottom = h - scoreboardH - topMargin  = h - 80 - 20
        //   left   = (w - scoreboardW) / 2         = (w - 720) / 2
        scoreboardVbo = uploadVbo(
            overlayRect(w, h, left = (w - 720) / 2, bottom = h - 80 - 20, quadW = 720, quadH = 80)
        )
        // Ad: full-screen. NOTE: must use overlayRect()'s vertex/texcoord pairing,
        // not FULLSCREEN_QUAD — FULLSCREEN_QUAD's pairing is only correct for the OES
        // camera pass, which additionally compensates via uTexMatrix (see uRotMatrix
        // comment above). The ad quad renders through the plain overlayProgram like
        // scoreboard/goal-banner/replay, with no such compensation, so reusing
        // FULLSCREEN_QUAD's convention here rendered every ad image upside down.
        adVbo = uploadVbo(overlayRect(w, h, left = 0, bottom = 0, quadW = w, quadH = h))

        // Goal banner: 720 × 110 px, bottom-centre, 30 px above the bottom edge
        goalBannerVbo = uploadVbo(
            overlayRect(w, h, left = (w - 720) / 2, bottom = 30, quadW = 720, quadH = 110)
        )

        // Penalty banner: up to 1100 × 110 px (wider than the goal banner —
        // its header carries team + penalty code + reason), bottom-centre,
        // stacked directly above the goal banner (goal banner top edge =
        // 30 + 110 = 140, plus a 10 px gap = 150). Width must match the
        // renderer's bitmap width exactly, or the text gets stretched.
        val penaltyW = penaltyBannerWidthFor(w)
        penaltyBannerVbo = uploadVbo(
            overlayRect(w, h, left = (w - penaltyW) / 2, bottom = 150, quadW = penaltyW, quadH = 110)
        )

        // Replay badge: 220 × 60 px, upper-left corner with 20 px margin
        replayVbo = uploadVbo(
            overlayRect(w, h, left = 20, bottom = h - 60 - 20, quadW = 220, quadH = 60)
        )

        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
    }

    // ── Render one frame (runs on glThread via OnFrameAvailableListener) ──

    private fun renderOneFrame() {
        val st = surfaceTexture ?: return

        // Latch the latest camera frame into the OES texture
        st.updateTexImage()
        st.getTransformMatrix(oesTexMatrix)

        // Panorama: latch the newest remote frame (if any) into its OES texture.
        if (panoramaEnabled) {
            val rst = remoteSurfaceTexture
            if (rst != null && remoteFrameAvailable) {
                remoteFrameAvailable = false
                runCatching {
                    rst.updateTexImage()
                    rst.getTransformMatrix(remoteTexMatrix)
                    remoteHasFrame = true
                }
            }
        }

        // Upload any pending overlay bitmaps.
        //
        // Scoreboard and goal-banner are fixed-size overlays: use texImage2D only
        // on the first upload (to allocate GPU memory) and texSubImage2D for every
        // subsequent update.  texSubImage2D reuses the existing GPU allocation, which
        // avoids the stall that texImage2D causes when it tears down and recreates
        // the texture object — saving a few milliseconds per scoreboard clock tick.
        //
        // The ad texture is variable-size (arbitrary images), so it always uses
        // texImage2D.
        pendingScoreboardBitmap?.let { bmp ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, scoreboardTexId)
            if (!scoreboardUploaded) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
            bmp.recycle()
            pendingScoreboardBitmap = null
            scoreboardUploaded = true
        }
        pendingAdBitmap?.let { bmp ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, adTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            // LocalAdRenderer owns the bitmap — do not recycle here
            pendingAdBitmap = null
            adUploaded = true
        }
        pendingGoalBannerBitmap?.let { bmp ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, goalBannerTexId)
            if (!goalBannerUploaded) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
            bmp.recycle()
            pendingGoalBannerBitmap = null
            goalBannerUploaded = true
        }
        pendingPenaltyBannerBitmap?.let { bmp ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, penaltyBannerTexId)
            if (!penaltyBannerUploaded) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
            bmp.recycle()
            pendingPenaltyBannerBitmap = null
            penaltyBannerUploaded = true
        }
        pendingReplayBitmap?.let { bmp ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, replayTexId)
            if (!replayUploaded) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
            bmp.recycle()
            pendingReplayBitmap = null
            replayUploaded = true
        }

        // Panorama analysis snapshot (every 2nd frame ≈ 15 fps, only if someone listens).
        frameCounter++
        if (panoramaEnabled && analysisFbo != 0 && frameCounter % 2L == 0L &&
            _analysisFrames.subscriptionCount.value > 0
        ) {
            renderAnalysisSnapshot()
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        if (panoramaEnabled) {
            // ── Pass 1 (panorama): stitched, cropped by the virtual camera ──
            drawPanorama(vcRect)
        } else {
            // ── Pass 1: draw camera full-screen (OES texture) ────────────────
            // Attribute/uniform locations are cached in doInitialize() — no per-frame
            // driver query overhead here.
            GLES20.glUseProgram(oesProgram)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraOesTexId)
            GLES20.glUniform1i(oesSmpLoc, 0)
            GLES20.glUniformMatrix4fv(oesMatLoc, 1, false, oesTexMatrix, 0)
            GLES20.glUniformMatrix4fv(oesRotLoc, 1, false, oesGeoRotMatrix, 0)
            drawVbo(fullscreenVbo, oesPosLoc, oesTcLoc)
        }

        // ── Pass 2: overlay quads with alpha blending ────────────────────
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(overlayProgram)
        GLES20.glUniform1i(ovSmpLoc, 0)

        if (showScoreboard && scoreboardUploaded) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, scoreboardTexId)
            drawVbo(scoreboardVbo, ovPosLoc, ovTcLoc)
        }
        if (showAd && adUploaded) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, adTexId)
            drawVbo(adVbo, ovPosLoc, ovTcLoc)
        }
        // Goal banner: bottom-centre, drawn last so it sits on top of everything
        if (showGoalBanner && goalBannerUploaded) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, goalBannerTexId)
            drawVbo(goalBannerVbo, ovPosLoc, ovTcLoc)
        }
        // Penalty banner: bottom-centre, stacked above the goal banner
        if (showPenaltyBanner && penaltyBannerUploaded) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, penaltyBannerTexId)
            drawVbo(penaltyBannerVbo, ovPosLoc, ovTcLoc)
        }
        // Replay badge: upper-left corner, only shown during replay
        if (showReplayIndicator && replayUploaded) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, replayTexId)
            drawVbo(replayVbo, ovPosLoc, ovTcLoc)
        }
        GLES20.glDisable(GLES20.GL_BLEND)

        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    // ── Panorama GL (runs on glThread) ────────────────────────────────────

    private fun frameAspect(): Float =
        if (frameWidth > 0 && frameHeight > 0) frameWidth.toFloat() / frameHeight else 16f / 9f

    private fun doEnablePanorama(remoteW: Int, remoteH: Int) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        remoteOesTexId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, remoteOesTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val st = SurfaceTexture(remoteOesTexId)
        st.setDefaultBufferSize(remoteW, remoteH)
        // Only raise a flag here: rendering stays driven by the LOCAL camera's
        // frames, and renderOneFrame() latches the newest remote frame each time.
        st.setOnFrameAvailableListener({ remoteFrameAvailable = true }, glHandler)
        remoteSurfaceTexture = st
        remoteInputSurface = Surface(st)
        remoteHasFrame = false
        remoteActive = false
        Matrix.setIdentityM(remoteTexMatrix, 0)

        panoProgram = buildProgram(PANO_VERT, PANO_FRAG)
        val link = IntArray(1)
        GLES20.glGetProgramiv(panoProgram, GLES20.GL_LINK_STATUS, link, 0)
        if (link[0] == GLES20.GL_FALSE) {
            GLES20.glDeleteProgram(panoProgram)
            panoProgram = 0
            return
        }
        pnPosLoc          = GLES20.glGetAttribLocation (panoProgram, "aPosition")
        pnTexMainLoc      = GLES20.glGetUniformLocation(panoProgram, "uTexMain")
        pnTexRemoteLoc    = GLES20.glGetUniformLocation(panoProgram, "uTexRemote")
        pnTexMatMainLoc   = GLES20.glGetUniformLocation(panoProgram, "uTexMatMain")
        pnTexMatRemoteLoc = GLES20.glGetUniformLocation(panoProgram, "uTexMatRemote")
        pnRotMainLoc      = GLES20.glGetUniformLocation(panoProgram, "uRotMain")
        pnRotRemoteLoc    = GLES20.glGetUniformLocation(panoProgram, "uRotRemote")
        pnCamMainLoc      = GLES20.glGetUniformLocation(panoProgram, "uCamMain")
        pnCamRemoteLoc    = GLES20.glGetUniformLocation(panoProgram, "uCamRemote")
        pnRectLoc         = GLES20.glGetUniformLocation(panoProgram, "uRect")
        pnPanoLoc         = GLES20.glGetUniformLocation(panoProgram, "uPano")
        pnHasRemoteLoc    = GLES20.glGetUniformLocation(panoProgram, "uHasRemote")
        pnRemoteGainLoc   = GLES20.glGetUniformLocation(panoProgram, "uRemoteGain")
        pnLensMainLoc     = GLES20.glGetUniformLocation(panoProgram, "uLensMain")
        pnLensRemoteLoc   = GLES20.glGetUniformLocation(panoProgram, "uLensRemote")

        camProgram = buildProgram(PANO_VERT, CAM_FRAG)
        camPosLoc    = GLES20.glGetAttribLocation (camProgram, "aPosition")
        camTexLoc    = GLES20.glGetUniformLocation(camProgram, "uTex")
        camTexMatLoc = GLES20.glGetUniformLocation(camProgram, "uTexMat")
        camRotLoc    = GLES20.glGetUniformLocation(camProgram, "uRot")
    }

    private fun doDisablePanorama() {
        panoramaEnabled = false
        remoteSurfaceTexture?.release()
        remoteInputSurface?.release()
        remoteSurfaceTexture = null
        remoteInputSurface = null
        if (remoteOesTexId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(remoteOesTexId), 0)
            remoteOesTexId = 0
        }
        if (panoProgram != 0) {
            GLES20.glDeleteProgram(panoProgram)
            panoProgram = 0
        }
        pnPosLoc = -1; pnTexMainLoc = -1; pnTexRemoteLoc = -1; pnTexMatMainLoc = -1; pnTexMatRemoteLoc = -1
        pnRotMainLoc = -1; pnRotRemoteLoc = -1; pnCamMainLoc = -1; pnCamRemoteLoc = -1
        pnRectLoc = -1; pnPanoLoc = -1; pnHasRemoteLoc = -1; pnRemoteGainLoc = -1
        if (camProgram != 0) {
            GLES20.glDeleteProgram(camProgram)
            camProgram = 0
        }
        camPosLoc = -1; camTexLoc = -1; camTexMatLoc = -1; camRotLoc = -1
        deleteAnalysisTarget()
        remoteHasFrame = false
        remoteActive = false
        remoteFrameAvailable = false
        vcRect = VirtualCameraRect.FULL
    }

    /** (Re)creates the analysis FBO so its aspect matches the current panorama. */
    private fun ensureAnalysisTarget() {
        val aspect = PanoramaGeometry.panoramaAspect(panoParams)
        val w = ANALYSIS_WIDTH
        val h = ((w / aspect).roundToInt() / 2 * 2).coerceIn(64, w)
        if (analysisFbo != 0 && w == analysisW && h == analysisH) return
        deleteAnalysisTarget()

        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val fbo = IntArray(1)
        GLES20.glGenFramebuffers(1, fbo, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            Log.e("OpenGlOverlay", "Analysis FBO incomplete: $status")
            GLES20.glDeleteFramebuffers(1, fbo, 0)
            GLES20.glDeleteTextures(1, tex, 0)
            return
        }
        analysisFbo = fbo[0]
        analysisTexId = tex[0]
        analysisW = w
        analysisH = h
        analysisBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    }

    private fun deleteAnalysisTarget() {
        if (analysisFbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(analysisFbo), 0)
        if (analysisTexId != 0) GLES20.glDeleteTextures(1, intArrayOf(analysisTexId), 0)
        analysisFbo = 0; analysisTexId = 0; analysisW = 0; analysisH = 0
        analysisBuffer = null
    }

    /** Renders the WHOLE panorama into the small FBO and publishes it (rows top-down). */
    private fun renderAnalysisSnapshot() {
        val buf = analysisBuffer ?: return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, analysisFbo)
        GLES20.glViewport(0, 0, analysisW, analysisH)
        drawPanorama(VirtualCameraRect.FULL)
        buf.clear()
        GLES20.glReadPixels(0, 0, analysisW, analysisH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, frameWidth, frameHeight)

        // GL rows are bottom-up; flip so row 0 is the top of the panorama.
        val row = analysisW * 4
        val out = ByteArray(row * analysisH)
        for (y in 0 until analysisH) {
            buf.position((analysisH - 1 - y) * row)
            buf.get(out, y * row, row)
        }
        _analysisFrames.tryEmit(AnalysisFrame(analysisW, analysisH, out, android.os.SystemClock.uptimeMillis()))
    }

    /** Draws the stitched panorama, cropped to [rect] (panorama coordinates), into the current target. */
    private fun drawPanorama(rect: VirtualCameraRect) {
        val p = panoParams
        GLES20.glUseProgram(panoProgram)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraOesTexId)
        GLES20.glUniform1i(pnTexMainLoc, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, remoteOesTexId)
        GLES20.glUniform1i(pnTexRemoteLoc, 1)

        GLES20.glUniformMatrix4fv(pnTexMatMainLoc, 1, false, oesTexMatrix, 0)
        GLES20.glUniformMatrix4fv(pnTexMatRemoteLoc, 1, false, remoteTexMatrix, 0)
        GLES20.glUniformMatrix2fv(pnRotMainLoc, 1, false, rotation2(videoRotationDeg), 0)
        GLES20.glUniformMatrix2fv(pnRotRemoteLoc, 1, false, rotation2(p.remoteRotationDeg), 0)
        GLES20.glUniformMatrix3fv(pnCamMainLoc, 1, false,
            PanoramaGeometry.toColumnMajor(PanoramaGeometry.mainWorldToCamera(p)), 0)
        GLES20.glUniformMatrix3fv(pnCamRemoteLoc, 1, false,
            PanoramaGeometry.toColumnMajor(PanoramaGeometry.remoteWorldToCamera(p)), 0)
        GLES20.glUniform4f(pnRectLoc, rect.centerX, rect.centerY, rect.widthFraction, rect.heightFraction)
        GLES20.glUniform4f(pnPanoLoc,
            PanoramaGeometry.panoramaHfovRad(p),
            PanoramaGeometry.tanHalfVfov(p),
            PanoramaGeometry.thetaMinRad(p),
            p.featherFraction.coerceAtLeast(0.001f))
        GLES20.glUniform4fv(pnLensMainLoc, 1,
            PanoramaGeometry.mainLens(p).uniform(p.mainEnabled || !p.remoteEnabled), 0)
        GLES20.glUniform4fv(pnLensRemoteLoc, 1, PanoramaGeometry.remoteLens(p).uniform(p.remoteEnabled), 0)
        GLES20.glUniform1f(pnHasRemoteLoc, if (remoteActive && remoteHasFrame) 1f else 0f)
        GLES20.glUniform1f(pnRemoteGainLoc, p.remoteGain)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, fullscreenVbo)
        GLES20.glEnableVertexAttribArray(pnPosLoc)
        GLES20.glVertexAttribPointer(pnPosLoc, 2, GLES20.GL_FLOAT, false, 4 * Float.SIZE_BYTES, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pnPosLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        // Overlay pass binds its 2-D textures on unit 0 without selecting it.
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    /** Renders the stitched virtual-camera view into a temporary FBO and reads it back. */
    private fun doCaptureVirtualFrame(w: Int, h: Int): AnalysisFrame? {
        if (!panoramaEnabled || panoProgram == 0) return null
        val tex = IntArray(1); val fbo = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glGenFramebuffers(1, fbo, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        try {
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return null
            GLES20.glViewport(0, 0, w, h)
            drawPanorama(vcRect)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            return AnalysisFrame(w, h, readFlipped(buf, w, h), android.os.SystemClock.uptimeMillis())
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fbo, 0)
            GLES20.glDeleteTextures(1, tex, 0)
            GLES20.glViewport(0, 0, frameWidth, frameHeight)
        }
    }

    /** Renders each camera upright (no stitching) into a temporary FBO and reads both back. */
    private fun doCaptureCameraFrames(w: Int, h: Int): Pair<AnalysisFrame, AnalysisFrame>? {
        if (!panoramaEnabled || camProgram == 0 || !(remoteActive && remoteHasFrame)) return null
        val tex = IntArray(1); val fbo = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glGenFramebuffers(1, fbo, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        try {
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return null
            GLES20.glViewport(0, 0, w, h)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            val now = android.os.SystemClock.uptimeMillis()
            drawCameraUpright(cameraOesTexId, oesTexMatrix, videoRotationDeg)
            val main = AnalysisFrame(w, h, readFlipped(buf, w, h), now)
            drawCameraUpright(remoteOesTexId, remoteTexMatrix, panoParams.remoteRotationDeg)
            val remote = AnalysisFrame(w, h, readFlipped(buf, w, h), now)
            return main to remote
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fbo, 0)
            GLES20.glDeleteTextures(1, tex, 0)
            GLES20.glViewport(0, 0, frameWidth, frameHeight)
        }
    }

    private fun drawCameraUpright(texId: Int, texMatrix: FloatArray, rotationDeg: Int) {
        GLES20.glUseProgram(camProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniform1i(camTexLoc, 0)
        GLES20.glUniformMatrix4fv(camTexMatLoc, 1, false, texMatrix, 0)
        GLES20.glUniformMatrix2fv(camRotLoc, 1, false, rotation2(rotationDeg), 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, fullscreenVbo)
        GLES20.glEnableVertexAttribArray(camPosLoc)
        GLES20.glVertexAttribPointer(camPosLoc, 2, GLES20.GL_FLOAT, false, 4 * Float.SIZE_BYTES, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(camPosLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /** glReadPixels of the current target, rows flipped so row 0 is the top. */
    private fun readFlipped(buf: ByteBuffer, w: Int, h: Int): ByteArray {
        buf.clear()
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        val row = w * 4
        val out = ByteArray(row * h)
        for (y in 0 until h) {
            buf.position((h - 1 - y) * row)
            buf.get(out, y * row, row)
        }
        return out
    }

    /**
     * Column-major mat2 for R(−deg): the texture-space equivalent of the
     * quad-geometry rotation the normal camera pass applies (see oesGeoRotMatrix).
     */
    private fun rotation2(deg: Int): FloatArray {
        val a = Math.toRadians(-deg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        return floatArrayOf(c, s, -s, c)
    }

    // ── GL helpers ────────────────────────────────────────────────────────

    private fun drawVbo(vbo: Int, posAttrib: Int, texAttrib: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        val stride = 4 * Float.SIZE_BYTES   // 4 floats: x, y, u, v
        GLES20.glEnableVertexAttribArray(posAttrib)
        GLES20.glVertexAttribPointer(posAttrib, 2, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(texAttrib)
        GLES20.glVertexAttribPointer(texAttrib, 2, GLES20.GL_FLOAT, false, stride, 2 * Float.SIZE_BYTES)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posAttrib)
        GLES20.glDisableVertexAttribArray(texAttrib)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /** Penalty banner width for a given frame width: the renderer default, never wider than the frame minus a 20 px margin each side. */
    private fun penaltyBannerWidthFor(frameW: Int): Int =
        minOf(PenaltyBannerRenderer.DEFAULT_WIDTH, frameW - 40).coerceAtLeast(320)

    private fun uploadVbo(data: FloatArray): Int {
        val buf = ByteBuffer
            .allocateDirect(data.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(data); rewind() }
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER, data.size * Float.SIZE_BYTES, buf, GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    /**
     * Build a TRIANGLE_STRIP quad (x, y, u, v) for an overlay at the given
     * pixel position. [left] and [bottom] are pixel coordinates from the
     * bottom-left of the frame (bottom-up, matching NDC convention).
     */
    private fun overlayRect(
        frameW: Int, frameH: Int,
        left: Int, bottom: Int,
        quadW: Int, quadH: Int
    ): FloatArray {
        val x0 =  2f * left            / frameW - 1f
        val x1 =  2f * (left + quadW)  / frameW - 1f
        val y0 =  2f * bottom          / frameH - 1f
        val y1 =  2f * (bottom + quadH)/ frameH - 1f
        return floatArrayOf(
            x0, y0, 0f, 1f,   // bottom-left
            x1, y0, 1f, 1f,   // bottom-right
            x0, y1, 0f, 0f,   // top-left
            x1, y1, 1f, 0f    // top-right
        )
    }

    /**
     * Renders a small "REPLAY" badge bitmap (220 × 60 px) suitable for the
     * upper-left corner of the stream. Called off the GL thread; result is
     * posted to [pendingReplayBitmap] for upload during [renderOneFrame].
     */
    private fun renderReplayBadge(): Bitmap {
        val w = 220; val h = 60
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 220, 40, 40)   // semi-transparent red
        }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 10f, 10f, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color     = Color.WHITE
            textSize  = 32f
            typeface  = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("REPLAY", w / 2f, h / 2f + textPaint.textSize / 3f, textPaint)
        return bm
    }

    private fun buildProgram(vertSrc: String, fragSrc: String): Int {
        val vs   = compileShader(GLES20.GL_VERTEX_SHADER,   vertSrc)
        val fs   = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        // Log link errors so GLSL mistakes are easy to diagnose via Logcat.
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == GLES20.GL_FALSE) {
            Log.e("OpenGlOverlay", "Program link failed: ${GLES20.glGetProgramInfoLog(prog)}")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, source)
        GLES20.glCompileShader(id)
        // Log compile errors so GLSL mistakes are easy to diagnose via Logcat.
        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] == GLES20.GL_FALSE) {
            Log.e("OpenGlOverlay", "Shader compile failed: ${GLES20.glGetShaderInfoLog(id)}")
        }
        return id
    }

    // ── GLSL sources ─────────────────────────────────────────────────────

    companion object {

        /** Width of the full-panorama analysis snapshot (height follows the panorama aspect). */
        private const val ANALYSIS_WIDTH = 1280

        // Panorama — vertex: vOut = output position, (0,0) top-left .. (1,1) bottom-right.
        private const val PANO_VERT = """
            attribute vec4 aPosition;
            varying   vec2 vOut;
            void main() {
                gl_Position = aPosition;
                vOut = vec2(aPosition.x * 0.5 + 0.5, 0.5 - aPosition.y * 0.5);
            }
        """

        // Panorama — fragment. MUST stay in sync with domain/panorama/PanoramaGeometry.kt:
        //  output pixel → virtual-camera rect (uRect) → panorama (pu,pv)
        //  → cylindrical world direction → each camera's frame (uCam*) → rectilinear or
        //  fisheye projection (uLens*) → texture coords (rotation uRot*, then SurfaceTexture matrix uTexMat*),
        //  feather-blended where both cameras see the point.
        // uPano = (panoramaHfovRad, tanHalfVfov, thetaMinRad, seam band width)
        // uLens* = (fisheye?, tanHalf (rectilinear) or halfRad (fisheye), aspect, enabled)
        private const val PANO_FRAG = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vOut;
            uniform samplerExternalOES uTexMain;
            uniform samplerExternalOES uTexRemote;
            uniform mat4 uTexMatMain;
            uniform mat4 uTexMatRemote;
            uniform mat2 uRotMain;
            uniform mat2 uRotRemote;
            uniform mat3 uCamMain;
            uniform mat3 uCamRemote;
            uniform vec4 uRect;
            uniform vec4 uPano;
            uniform float uHasRemote;
            uniform float uRemoteGain;
            uniform vec4 uLensMain;
            uniform vec4 uLensRemote;

            // Returns (u, v) and sets ok = 1 when the camera sees direction d; ax = |x| (0 = centre, 1 = edge).
            // PanoramaGeometry.projectInto: rectilinear x = tan/tanHalf, fisheye r = angle/halfAngle.
            vec2 camUv(mat3 worldToCam, vec4 lens, vec3 d, out float ok, out float ax) {
                vec3 c = worldToCam * d;
                ok = 0.0; ax = 1.0;
                if (lens.w < 0.5) return vec2(0.0);
                float x; float y;
                if (lens.x < 0.5) {
                    if (c.z <= 0.0001) return vec2(0.0);
                    x = c.x / c.z / lens.y;
                    y = c.y / c.z / lens.y * lens.z;
                } else {
                    float a = acos(clamp(c.z / length(c), -1.0, 1.0));
                    float rxy = length(c.xy);
                    if (rxy < 0.000001) { x = 0.0; y = 0.0; }
                    else {
                        float r = a / lens.y;
                        x = r * c.x / rxy;
                        y = r * c.y / rxy * lens.z;
                    }
                }
                if (abs(x) > 1.0 || abs(y) > 1.0) return vec2(0.0);
                ok = 1.0; ax = abs(x);
                return vec2((x + 1.0) * 0.5, (y + 1.0) * 0.5);
            }

            void main() {
                vec2 p = vec2(uRect.x + (vOut.x - 0.5) * uRect.z,
                              uRect.y + (vOut.y - 0.5) * uRect.w);
                float theta = uPano.z + p.x * uPano.x;
                float yy = (0.5 - p.y) * 2.0 * uPano.y;
                vec3 d = vec3(sin(theta), yy, cos(theta));

                float okM; float axM; vec2 tM = camUv(uCamMain, uLensMain, d, okM, axM);
                float okR; float axR; vec2 tR = camUv(uCamRemote, uLensRemote, d, okR, axR);
                okR *= uHasRemote;

                // Narrow seam (PanoramaGeometry.seamWeights): in the overlap each pixel comes
                // from the camera it's more central in; only a band of width uPano.w around
                // the middle is cross-faded. A wide 50/50 mix showed double images.
                float wM = okM;
                float wR = okR;
                if (okM > 0.0 && okR > 0.0) {
                    wM = clamp(0.5 + (axR - axM) / (2.0 * uPano.w), 0.0, 1.0);
                    wR = 1.0 - wM;
                }

                vec3 col = vec3(0.0);
                float sum = wM + wR;
                if (wM > 0.0) {
                    vec2 t = (uRotMain * (tM * 2.0 - 1.0) + 1.0) * 0.5;
                    col += texture2D(uTexMain, (uTexMatMain * vec4(t, 0.0, 1.0)).xy).rgb * wM;
                }
                if (wR > 0.0) {
                    vec2 t = (uRotRemote * (tR * 2.0 - 1.0) + 1.0) * 0.5;
                    col += texture2D(uTexRemote, (uTexMatRemote * vec4(t, 0.0, 1.0)).xy).rgb * uRemoteGain * wR;
                }
                gl_FragColor = sum > 0.0 ? vec4(col / sum, 1.0) : vec4(0.0, 0.0, 0.0, 1.0);
            }
        """

        // One camera, upright, full frame (seam auto-alignment snapshots). Same texture
        // convention as camUv(): tc origin bottom-left, so vOut.y (top-down) is flipped.
        private const val CAM_FRAG = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vOut;
            uniform samplerExternalOES uTex;
            uniform mat4 uTexMat;
            uniform mat2 uRot;
            void main() {
                vec2 tc = vec2(vOut.x, 1.0 - vOut.y);
                vec2 t = (uRot * (tc * 2.0 - 1.0) + 1.0) * 0.5;
                gl_FragColor = vec4(texture2D(uTex, (uTexMat * vec4(t, 0.0, 1.0)).xy).rgb, 1.0);
            }
        """

        // Full-screen quad: bottom-left → bottom-right → top-left → top-right (TRIANGLE_STRIP)
        private val FULLSCREEN_QUAD = floatArrayOf(
            -1f, -1f,  0f, 0f,
             1f, -1f,  1f, 0f,
            -1f,  1f,  0f, 1f,
             1f,  1f,  1f, 1f
        )

        // OES (camera) — vertex
        // uRotMatrix rotates the quad geometry (vertex positions) to correct for
        // sensor orientation.  Rotating the geometry rather than the texture coords
        // keeps the fix independent of the Y-flip already embedded in uTexMatrix.
        private const val OES_VERT = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying   vec2 vTexCoord;
            uniform   mat4 uTexMatrix;
            uniform   mat4 uRotMatrix;
            void main() {
                gl_Position = uRotMatrix * aPosition;
                vTexCoord   = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """

        // OES (camera) — fragment; requires the OES extension for samplerExternalOES
        private const val OES_FRAG = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """

        // 2-D overlay — vertex (no transform needed; positions are pre-computed in NDC)
        private const val OVERLAY_VERT = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying   vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord   = aTexCoord;
            }
        """

        // 2-D overlay — fragment (uses standard RGBA alpha blending from glBlendFunc)
        private const val OVERLAY_FRAG = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """
    }
}

package com.example.salibandystreamingapp.presentation.panorama

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.panorama.ActionFocusEstimator
import com.example.salibandystreamingapp.domain.panorama.CameraPlacement
import com.example.salibandystreamingapp.domain.panorama.CameraRig
import com.example.salibandystreamingapp.domain.panorama.CourtCalibration
import com.example.salibandystreamingapp.domain.panorama.CourtDetector
import com.example.salibandystreamingapp.domain.panorama.CourtFraming
import com.example.salibandystreamingapp.domain.panorama.CourtModel
import com.example.salibandystreamingapp.domain.panorama.DetectionKind
import com.example.salibandystreamingapp.domain.panorama.MotionBlobDetector
import com.example.salibandystreamingapp.domain.panorama.PlayContext
import com.example.salibandystreamingapp.domain.panorama.PlayDirectionTracker
import com.example.salibandystreamingapp.domain.panorama.TeamColourClassifier
import com.example.salibandystreamingapp.domain.panorama.AnalysisFrame
import com.example.salibandystreamingapp.domain.panorama.Detection
import com.example.salibandystreamingapp.domain.panorama.FocusSource
import com.example.salibandystreamingapp.domain.panorama.FocusTarget
import com.example.salibandystreamingapp.domain.panorama.FollowTuning
import com.example.salibandystreamingapp.domain.panorama.MotionActivityAnalyzer
import com.example.salibandystreamingapp.domain.panorama.PanoramaGeometry
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import com.example.salibandystreamingapp.domain.panorama.GrayImage
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.panorama.SeamCalibrator
import com.example.salibandystreamingapp.domain.panorama.VideoLinkProtocol
import com.example.salibandystreamingapp.domain.panorama.VirtualCameraController
import com.example.salibandystreamingapp.domain.panorama.VirtualCameraRect
import com.example.salibandystreamingapp.domain.port.outbound.ActionCameraReceiverPort
import com.example.salibandystreamingapp.domain.port.outbound.ObjectDetectorPort
import com.example.salibandystreamingapp.domain.port.outbound.PanoramaCompositorPort
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraReceiverPort
import com.example.salibandystreamingapp.infrastructure.camera.CameraFovEstimator
import com.example.salibandystreamingapp.infrastructure.storage.PanoramaSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

private const val TAG = "PanoramaSession"

data class PanoramaUiState(
    /** The persisted on/off switch — takes effect at the next stream start. */
    val enabledSetting: Boolean = false,
    /** True while a live stream is actually running in panorama mode. */
    val active: Boolean = false,
    val remoteState: RemoteCameraState = RemoteCameraState.IDLE,
    val localAddresses: List<String> = emptyList(),
    val port: Int = VideoLinkProtocol.DEFAULT_PORT,
    val params: PanoramaParams = PanoramaParams(),
    val autoFollow: Boolean = true,
    val tuning: FollowTuning = FollowTuning(),
    val rect: VirtualCameraRect = VirtualCameraRect.FULL,
    val focusSource: FocusSource? = null,
    val detectorAvailable: Boolean = false,
    val miniMap: Bitmap? = null,
    val detections: List<Detection> = emptyList(),
    /** Seam auto-alignment running. */
    val aligning: Boolean = false,
    /** Result of the last auto-alignment, for the panel. */
    val alignMessage: String? = null,
    /** Playing floor found from its colour (needed for "goal in view"). */
    val courtFound: Boolean = false,
    /** Saving AI debug data (panorama snapshots + log) for offline tuning. */
    val recordingAi: Boolean = false,
    val recordingPath: String? = null,
    /** Jersey colours (0xRRGGBB) of team 0 and team 1 once told apart. */
    val teamColours: Pair<Int, Int>? = null,
    /** Direction of play and estimated possession, once a line-up has been seen. */
    val play: PlayContext? = null,
    /** Which cameras build the panorama (saved choice; slot changes apply at the next stream start). */
    val rig: CameraRig = CameraRig(),
    /** The rig the running stream was started with. */
    val activeRig: CameraRig? = null,
    /** Action camera over WiFi: stream URL in use and a short status line. */
    val actionCamUrl: String? = null,
    val actionCamStatus: String? = null,
    /** Where the camera stands; anything but SIDE_CENTRE uses the court calibration. */
    val placement: CameraPlacement = CameraPlacement.SIDE_CENTRE,
    val courtCalibrated: Boolean = false,
    /** Court-corner marking on the mini-map in progress, and the points tapped so far. */
    val marking: Boolean = false,
    val markPoints: List<Pair<Float, Float>> = emptyList(),
    /** Second pair of marked points = centre line ends (behind a goal) instead of the other end. */
    val markSecondAtCentre: Boolean = false,
    /** Court lines (panorama polylines) of the saved or previewed calibration, for the mini-map. */
    val courtOutline: List<List<FloatArray>>? = null,
    val courtMessage: String? = null,
    /** Automatic rink detection running / retrying. */
    val courtDetecting: Boolean = false,
    /** The saved court came from automatic detection (vs. tapped by hand). */
    val courtAuto: Boolean = false,
)

/**
 * Main-phone orchestrator for two-phone panorama streaming.
 *
 * Started by StreamingViewModel right after the GL compositor is initialised, and
 * stopped right before it's released. While running it:
 *  1. switches the compositor into panorama mode and starts the remote-camera
 *     receiver, decoding into the compositor's remote surface;
 *  2. runs the AI loop on compositor analysis frames (motion + optional detector
 *     → [ActionFocusEstimator]);
 *  3. ticks the [VirtualCameraController] at ~30 Hz and pushes the crop to the
 *     compositor;
 *  4. publishes [state] for the operator panel (mini-map, status, calibration).
 *
 * A @Singleton rather than a ViewModel so StreamingViewModel (stream lifecycle)
 * and PanoramaViewModel (operator panel) share one instance.
 */
@Singleton
class PanoramaSession @Inject constructor(
    private val compositor: PanoramaCompositorPort,
    private val receiver: RemoteCameraReceiverPort,
    private val actionCam: ActionCameraReceiverPort,
    private val detector: ObjectDetectorPort,
    private val settings: PanoramaSettingsStore,
    private val fovEstimator: CameraFovEstimator,
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(PanoramaUiState())
    val state: StateFlow<PanoramaUiState> = _state.asStateFlow()

    private var sessionJob: Job? = null
    private val controller = VirtualCameraController()   // guarded by synchronized(controller)
    private val estimator = ActionFocusEstimator()
    /** Same AI, working in court coordinates (camera in a corner / behind a goal). */
    private val courtEstimator = ActionFocusEstimator()
    @Volatile private var courtCal: CourtCalibration? = null
    private var previewCal: CourtCalibration? = null
    /** Automatic rink detection: wanted, running, last try, best result so far and tries. */
    @Volatile private var detectWanted = false
    @Volatile private var detectRunning = false
    private var lastDetectMs = 0L
    private var detectBest: CourtDetector.Result? = null
    private var detectTries = 0
    private val motion = MotionActivityAnalyzer()
    private val courtModel = CourtModel()
    private val blobs = MotionBlobDetector()
    private val teams = TeamColourClassifier()
    private val playTracker = PlayDirectionTracker()
    private var lastHdMs = 0L
    /** Saved calibration + phone FOV; the effective params are rig.applyTo(base). */
    @Volatile private var base = PanoramaParams()
    @Volatile private var recorder: AiDebugRecorder? = null
    @Volatile private var lastRect = VirtualCameraRect.FULL
    @Volatile private var latestTarget: FocusTarget? = null
    @Volatile private var detectorAvailable = false
    private var lastMiniMapMs = 0L
    private val t0 = System.nanoTime()
    private fun nowSec(): Double = (System.nanoTime() - t0) / 1e9

    init {
        scope.launch {
            val enabled = settings.isEnabled()
            val auto = settings.isAutoFollow()
            base = settings.getParams(fovEstimator.backCameraHfovDeg())
            val rig = settings.getRig()
            val params = rig.applyTo(base)
            val tuning = settings.getTuning()
            courtCal = settings.getCourtCalibration()
            val placement = settings.getPlacement()
            _state.update {
                it.copy(enabledSetting = enabled, autoFollow = auto, params = params, tuning = tuning, rig = rig,
                    placement = placement, courtCalibrated = courtCal != null)
            }
            refreshOutline()
            applyTuning(tuning)
        }
    }

    /**
     * Turns panorama mode on for the current stream if the operator enabled it.
     * Call after OverlayRendererPort.initialize(). Returns true if panorama is running.
     */
    suspend fun startIfEnabled(): Boolean {
        if (!settings.isEnabled()) return false
        stop()
        base = settings.getParams(fovEstimator.backCameraHfovDeg())
        val rig = settings.getRig()
        val params = rig.applyTo(base)
        val surface = withContext(Dispatchers.IO) { compositor.enablePanorama(params, 1920, 1080) }
        if (surface == null) {
            Log.w(TAG, "Compositor could not enter panorama mode — streaming single camera")
            return false
        }
        when (rig.remoteSlot) {
            CameraRig.RemoteSlot.CAMERA_PHONE -> receiver.start(VideoLinkProtocol.DEFAULT_PORT, surface)
            CameraRig.RemoteSlot.ACTION_CAM_WIFI -> actionCam.start(rig.actionCamUrl, surface)
            CameraRig.RemoteSlot.NONE -> compositor.setRemoteFeedActive(false)
        }
        _state.update { it.copy(params = params, rig = rig, activeRig = rig) }
        applyTuning(settings.getTuning())
        synchronized(controller) {
            controller.reset(0.5f, 0.9f)
            controller.allowedRange = PanoramaGeometry.coverageWithoutRemote(params)
        }
        if (_state.value.placement != CameraPlacement.SIDE_CENTRE && courtCal == null) requestAutoDetect()
        estimator.reset()
        courtEstimator.reset()
        motion.reset()
        courtModel.reset()
        blobs.reset()
        teams.reset()
        playTracker.reset()
        latestTarget = null
        if (_state.value.recordingAi) openRecorder()

        val job = Job(scope.coroutineContext[Job])
        sessionJob = job
        val s = CoroutineScope(scope.coroutineContext + job)

        val autoFollow = settings.isAutoFollow()
        _state.update {
            it.copy(
                active = true,
                params = params,
                autoFollow = autoFollow,
                localAddresses = receiver.localAddresses(),
                rect = VirtualCameraRect.FULL,
            )
        }

        val remoteState = when (rig.remoteSlot) {
            CameraRig.RemoteSlot.CAMERA_PHONE -> receiver.state
            CameraRig.RemoteSlot.ACTION_CAM_WIFI -> actionCam.state
            CameraRig.RemoteSlot.NONE -> flowOf(RemoteCameraState.IDLE)
        }
        remoteState.onEach { st ->
            val connected = st == RemoteCameraState.CONNECTED
            if (rig.remoteSlot != CameraRig.RemoteSlot.NONE) compositor.setRemoteFeedActive(connected)
            synchronized(controller) {
                controller.allowedRange =
                    if (connected) 0f..1f else PanoramaGeometry.coverageWithoutRemote(_state.value.params)
            }
            _state.update { it.copy(remoteState = st, localAddresses = receiver.localAddresses()) }
        }.launchIn(s)
        if (rig.remoteSlot == CameraRig.RemoteSlot.ACTION_CAM_WIFI) {
            combine(actionCam.activeUrl, actionCam.status) { u, m -> u to m }
                .onEach { (u, m) -> _state.update { it.copy(actionCamUrl = u, actionCamStatus = m) } }
                .launchIn(s)
        }

        // Remote rotation is an operator setting (PANO panel → "Rotate other phone"),
        // not taken from the camera phone's META: its encoded frames are already
        // upright for a landscape phone, so the right value is normally 0.

        // AI loop. conflate(): if analysis is slower than the ~10 fps snapshots, skip stale ones.
        s.launch {
            detectorAvailable = detector.isAvailable   // loads the model (off the main thread)
            _state.update { it.copy(detectorAvailable = detectorAvailable) }
            compositor.analysisFrames.conflate().collect { frame -> analyze(frame) }
        }

        // Virtual-camera ticker.
        s.launch {
            var last = nowSec()
            var lastPublished = VirtualCameraRect.FULL
            while (isActive) {
                delay(33)
                val now = nowSec()
                val dt = (now - last).toFloat()
                last = now
                val st = _state.value
                val out = synchronized(controller) {
                    controller.update(if (st.autoFollow) latestTarget else null, dt, now)
                }
                val rect = PanoramaGeometry.fitRect(out.x, out.y, out.widthFraction, st.params, 16f / 9f)
                compositor.setVirtualCamera(rect)
                lastRect = rect
                if (abs(rect.centerX - lastPublished.centerX) > 0.003f ||
                    abs(rect.widthFraction - lastPublished.widthFraction) > 0.003f ||
                    st.focusSource != out.source
                ) {
                    lastPublished = rect
                    _state.update { it.copy(rect = rect, focusSource = out.source) }
                }
            }
        }
        return true
    }

    /** Stops panorama mode. Call BEFORE OverlayRendererPort.release() so the decoder stops first. */
    fun stop() {
        sessionJob?.cancel()
        sessionJob = null
        receiver.stop()
        actionCam.stop()
        compositor.disablePanorama()
        latestTarget = null
        recorder?.close()
        recorder = null
        _state.update {
            it.copy(active = false, remoteState = RemoteCameraState.IDLE, miniMap = null,
                detections = emptyList(), focusSource = null, activeRig = null,
                actionCamUrl = null, actionCamStatus = null)
        }
    }

    // ── operator actions ──────────────────────────────────────────────────

    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(enabledSetting = enabled) }
        scope.launch { settings.setEnabled(enabled) }
    }

    fun setAutoFollow(auto: Boolean) {
        _state.update { it.copy(autoFollow = auto) }
        scope.launch { settings.setAutoFollow(auto) }
    }

    /** Tap on the mini-map: aim there for a few seconds, then auto-follow resumes. */
    fun aimAt(panoramaX: Float) {
        synchronized(controller) { controller.aimAt(panoramaX, nowSec()) }
    }

    /** Follow speed / zoom-out / lead-room sliders. Applies immediately, also mid-stream. */
    fun updateTuning(tuning: FollowTuning, persist: Boolean) {
        applyTuning(tuning)
        _state.update { it.copy(tuning = tuning) }
        if (persist) scope.launch { settings.saveTuning(tuning) }
    }

    /** Court-space AI on: camera not on the side line, and the court corners are marked. */
    private fun courtMode(): Boolean = courtCal != null && _state.value.placement != CameraPlacement.SIDE_CENTRE

    private fun applyTuning(t: FollowTuning) {
        synchronized(controller) { controller.config = placementConfig(t.controllerConfig()) }
        courtEstimator.config = CourtFraming.estimatorConfig(t.estimatorConfig())
        // The estimator must know the widest frame the compositor can really show, or its
        // "keep the goal in view" maths would assume a wider picture than viewers get.
        val maxCrop = PanoramaGeometry.fitRect(0.5f, 0.5f, 1f, _state.value.params, 16f / 9f).widthFraction
        estimator.config = t.estimatorConfig().copy(maxWidth = maxCrop)
    }

    /**
     * Virtual-camera tweaks per camera position (court mode only). From a corner or
     * behind a goal the play moves towards / away from the camera, so the crop must zoom
     * a lot more (far end tiny, near end big) and tilt with the play.
     */
    private fun placementConfig(c: VirtualCameraController.Config): VirtualCameraController.Config {
        if (!courtMode()) return c
        return when (_state.value.placement) {
            CameraPlacement.SIDE_CENTRE -> c
            CameraPlacement.SIDE_OFFSET -> c.copy(minWidth = 0.15f, maxZoomSpeed = c.maxZoomSpeed * 1.5f, zoomDeadZone = 0.18f)
            CameraPlacement.CORNER -> c.copy(
                minWidth = 0.1f, maxZoomSpeed = c.maxZoomSpeed * 2.5f, zoomDeadZone = 0.12f,
                tiltDeadZone = 0.04f, maxTiltSpeed = 0.15f, tiltSmoothTimeSec = 0.9f,
            )
            CameraPlacement.BEHIND_GOAL -> c.copy(
                minWidth = 0.1f, maxZoomSpeed = c.maxZoomSpeed * 3.5f, zoomDeadZone = 0.12f,
                tiltDeadZone = 0.03f, maxTiltSpeed = 0.25f, tiltSmoothTimeSec = 0.7f,
            )
        }
    }

    // ── camera position + court corners ───────────────────────────────────

    fun setPlacement(p: CameraPlacement) {
        _state.update {
            it.copy(
                placement = p,
                courtMessage = if (p != CameraPlacement.SIDE_CENTRE && courtCal == null)
                    "Mark the court corners on the mini-map so the AI knows where the court is." else null,
            )
        }
        applyTuning(_state.value.tuning)
        refreshOutline()
        if (p != CameraPlacement.SIDE_CENTRE && courtCal == null) requestAutoDetect()
        scope.launch { settings.setPlacement(p) }
    }

    /**
     * Find the rink automatically from the boards. Runs on the next analysis frames
     * (every 2 s, up to 8 tries — players move, so a later frame may see more board),
     * keeping the best match; accepts at once on a very good match.
     */
    fun requestAutoDetect() {
        detectWanted = true
        detectBest = null
        detectTries = 0
        _state.update {
            it.copy(courtDetecting = true,
                courtMessage = if (it.active) "Looking for the rink…" else "The rink is searched for when the stream starts.")
        }
    }

    private fun maybeDetectCourt(frame: AnalysisFrame) {
        if (!detectWanted || detectRunning || frame.timestampMs - lastDetectMs < 2_000) return
        lastDetectMs = frame.timestampMs
        detectRunning = true
        val params = _state.value.params
        scope.launch {
            try {
                val r = CourtDetector.detect(frame, params)
                detectTries++
                if (r.calibration != null && r.fit > (detectBest?.fit ?: -1f)) detectBest = r
                val best = detectBest
                val done = (best != null && best.fit >= CourtDetector.GOOD_FIT) || detectTries >= 8
                if (done) {
                    detectWanted = false
                    // Local copy: smart casts don't work on properties of classes from another module (:shared).
                    val cal = best?.calibration
                    if (best != null && cal != null && best.fit >= CourtDetector.MIN_FIT) {
                        applyCourt(cal, auto = true)
                        _state.update {
                            it.copy(courtDetecting = false, courtMessage = best.message + " — check the yellow lines on the mini-map.")
                        }
                    } else {
                        _state.update {
                            it.copy(courtDetecting = false,
                                courtMessage = "Couldn't find the rink automatically (${r.message}). Mark the corners by hand.")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Court detection failed", e)
            } finally {
                detectRunning = false
            }
        }
    }

    private fun applyCourt(cal: CourtCalibration, auto: Boolean) {
        courtCal = cal
        courtEstimator.reset(); playTracker.reset()
        _state.update { it.copy(courtCalibrated = true, courtAuto = auto) }
        refreshOutline()
        applyTuning(_state.value.tuning)
        scope.launch { settings.saveCourtCalibration(cal) }
    }

    /** Starts tapping court points on the mini-map. */
    fun startMarking(secondAtCentre: Boolean) {
        if (!_state.value.active) {
            _state.update { it.copy(courtMessage = "Start the stream first — the corners are marked on the live mini-map.") }
            return
        }
        detectWanted = false
        // Start from the current court (e.g. found automatically) when its points are in the picture,
        // so a correction only needs the wrong points moved.
        val params = _state.value.params
        val start = courtCal?.let { cal ->
            val sets = if (secondAtCentre) listOf(
                listOf(0f to 0f, 0f to 1f, 0.5f to 1f, 0.5f to 0f), listOf(1f to 0f, 1f to 1f, 0.5f to 1f, 0.5f to 0f),
            ) else listOf(listOf(0f to 0f, 0f to 1f, 1f to 1f, 1f to 0f))
            sets.map { set -> set.map { (u, v) -> cal.courtToPanorama(u, v, params).let { q -> q[0] to q[1] } } }
                .firstOrNull { pts -> pts.all { (pu, pv) -> pu in 0.01f..0.99f && pv in 0.01f..0.99f } }
        }.orEmpty()
        previewCal = if (start.size == 4) CourtCalibration.fromPanoramaPoints(start, params, secondAtCentre) else null
        _state.update {
            it.copy(marking = true, markPoints = start, markSecondAtCentre = secondAtCentre,
                courtMessage = if (start.isNotEmpty()) "Tap near a point to move it, then Save." else null,
                courtDetecting = false)
        }
        refreshOutline()
    }

    /** A tap during marking: adds a point, or moves the nearest one once all four are placed. */
    fun markPoint(pu: Float, pv: Float) {
        val st = _state.value
        if (!st.marking) return
        val pts = st.markPoints.toMutableList()
        if (pts.size < 4) pts += pu to pv
        else {
            val i = pts.indices.minByOrNull { (pts[it].first - pu).let { d -> d * d } + (pts[it].second - pv).let { d -> d * d } }!!
            pts[i] = pu to pv
        }
        previewCal = if (pts.size == 4) CourtCalibration.fromPanoramaPoints(pts, st.params, st.markSecondAtCentre) else null
        _state.update {
            it.copy(
                markPoints = pts,
                courtMessage = when {
                    pts.size == 4 && previewCal == null -> "Those four points don't make a court — tap near a point to move it."
                    pts.size == 4 -> "Check the drawn court lines; tap near a point to move it, then Save."
                    else -> null
                },
            )
        }
        refreshOutline()
    }

    fun saveMarking() {
        val cal = previewCal ?: return
        previewCal = null
        _state.update { it.copy(marking = false, markPoints = emptyList(), courtMessage = "Court saved.") }
        applyCourt(cal, auto = false)
    }

    fun cancelMarking() {
        previewCal = null
        _state.update { it.copy(marking = false, markPoints = emptyList(), courtMessage = null) }
        refreshOutline()
    }

    fun clearCourt() {
        courtCal = null
        _state.update { it.copy(courtCalibrated = false, courtAuto = false, courtMessage = null) }
        refreshOutline()
        applyTuning(_state.value.tuning)
        scope.launch { settings.saveCourtCalibration(null) }
    }

    private fun refreshOutline() {
        val st = _state.value
        val cal = if (st.marking) previewCal else courtCal?.takeIf { st.placement != CameraPlacement.SIDE_CENTRE }
        val outline = cal?.let { runCatching { CourtFraming.outline(it, st.params) }.getOrNull() }
        _state.update { it.copy(courtOutline = outline) }
    }

    /** Start/stop saving AI debug data (panorama snapshots + log) for offline tuning. */
    fun setRecordingAi(on: Boolean) {
        _state.update { it.copy(recordingAi = on) }
        if (on && _state.value.active) openRecorder()
        if (!on) {
            recorder?.close()
            recorder = null
            _state.update { it.copy(recordingPath = null) }
        }
    }

    private fun openRecorder() {
        recorder?.close()
        val base = context.getExternalFilesDir("pano_debug") ?: File(context.filesDir, "pano_debug")
        val dir = File(base, SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()))
        recorder = AiDebugRecorder(dir)
        _state.update { it.copy(recordingPath = dir.absolutePath) }
    }

    /**
     * Edits on the effective parameters (sliders, auto-align). Split back into the saved
     * calibration and the rig's action-camera FOV, see [CameraRig.split].
     */
    fun updateParams(params: PanoramaParams, persist: Boolean) {
        val st0 = _state.value
        val rig0 = st0.activeRig ?: st0.rig
        val (newBase, newRig) = rig0.split(params, base)
        base = newBase
        val effective = newRig.applyTo(newBase)
        _state.update {
            it.copy(
                params = effective,
                rig = if (it.activeRig == null || it.rig == it.activeRig) newRig else it.rig,
                activeRig = it.activeRig?.let { newRig },
            )
        }
        applyTuning(_state.value.tuning)
        compositor.updatePanoramaParams(effective)
        refreshOutline()
        if (_state.value.remoteState != RemoteCameraState.CONNECTED) {
            synchronized(controller) { controller.allowedRange = PanoramaGeometry.coverageWithoutRemote(effective) }
        }
        if (persist) scope.launch {
            settings.saveParams(newBase)
            if (_state.value.activeRig == null || _state.value.rig == newRig) settings.saveRig(newRig)
        }
    }

    /**
     * Camera setup choice from the panel. Lens / FOV changes apply live when the running
     * stream uses the same cameras; a different setup, link or URL applies at the next start.
     */
    fun setRig(rig: CameraRig, persist: Boolean) {
        val st = _state.value
        val running = st.activeRig
        val sameSlots = running != null && running.setup == rig.setup && running.link == rig.link &&
            running.actionCamUrl == rig.actionCamUrl
        when {
            running == null -> _state.update { it.copy(rig = rig, params = rig.applyTo(base)) }
            sameSlots -> {
                val effective = rig.applyTo(base)
                _state.update { it.copy(rig = rig, activeRig = rig, params = effective) }
                applyTuning(_state.value.tuning)
                compositor.updatePanoramaParams(effective)
            }
            else -> _state.update { it.copy(rig = rig) }
        }
        if (persist) scope.launch { settings.saveRig(rig) }
    }

    /**
     * The camera the stream must open: the USB camera (HDMI capture adapter) when the
     * panorama is on and its setup takes the action camera over HDMI; otherwise null
     * (the operator's normal camera choice applies).
     */
    suspend fun requiredCameraSource(): CameraSource? =
        if (settings.isEnabled() && settings.getRig().needsUsbCamera) CameraSource.EXTERNAL else null

    /**
     * Seam auto-alignment: snapshot both cameras, search the calibration that makes
     * their shared strip around the centre line match best (angle between phones,
     * other phone's tilt/roll, which half this phone films), plus the brightness
     * difference, then apply and save it. See [SeamCalibrator].
     */
    fun autoAlign() {
        val st = _state.value
        if (st.aligning) return
        if (st.activeRig?.isSingleCamera == true) {
            _state.update { it.copy(alignMessage = "Only one camera in this setup — nothing to align.") }
            return
        }
        if (!st.active || st.remoteState != RemoteCameraState.CONNECTED) {
            _state.update { it.copy(alignMessage = "Start the stream and connect the second camera first.") }
            return
        }
        _state.update { it.copy(aligning = true, alignMessage = "Aligning…") }
        scope.launch {
            val message = try {
                val frames = compositor.captureCameraFrames(640, 360)
                if (frames == null) {
                    "No picture from the second camera yet — try again in a moment."
                } else {
                    val start = _state.value.params
                    val result = SeamCalibrator.calibrate(
                        GrayImage.fromRgba(frames.first), GrayImage.fromRgba(frames.second), start,
                    )
                    if (result.success) {
                        // Keep the operator's rotation; everything else comes from the fit.
                        updateParams(result.params.copy(remoteRotationDeg = start.remoteRotationDeg), persist = true)
                        "Seam aligned (match ${"%.0f".format(result.score * 100)} %)."
                    } else {
                        "Couldn't find matching detail where the pictures overlap. Make sure both phones " +
                            "see the centre line area, the other picture is upright, and try again."
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Auto-align failed", e)
                "Auto-align failed: ${e.message}"
            }
            _state.update { it.copy(aligning = false, alignMessage = message) }
        }
    }

    // ── AI ────────────────────────────────────────────────────────────────

    private fun analyze(frame: AnalysisFrame) {
        try {
            maybeDetectCourt(frame)
            courtModel.update(frame)
            val m = motion.analyze(frame)
            // With an AI model: its people (feet on the court) and ball. Without: moving blobs on the court.
            val cal = courtCal
            val inCourtMode = cal != null && _state.value.placement != CameraPlacement.SIDE_CENTRE
            val dets = if (detectorAvailable) {
                detector.detect(frame).filter {
                    // In court mode the calibration decides what's on the court (CourtFraming.toCourtFrame).
                    inCourtMode || it.kind == DetectionKind.BALL || courtModel.isOnCourt(it.centerX, it.centerY + it.height / 2f)
                }
            } else {
                blobs.detect(frame, courtModel)
            }
            val court = if (inCourtMode) CourtFraming.COURT else courtModel.extents()
            // Teams by jersey colour → direction of play (from line-ups) → estimated possession.
            val tagged = teams.classify(frame, dets, courtModel.floorColour)
            val play: PlayContext?
            val target: FocusTarget?
            if (inCourtMode) {
                // Corner / behind a goal: decide in court coordinates, frame back in the picture.
                val params = _state.value.params
                val courtDets = CourtFraming.toCourtFrame(tagged, cal!!, params)
                play = playTracker.update(courtDets, CourtFraming.COURT, frame.timestampMs)
                target = courtEstimator.estimate(courtDets, null, frame.timestampMs, CourtFraming.COURT, play)
                    ?.let { CourtFraming.toPanoramaTarget(it, cal, params) }
            } else {
                play = playTracker.update(tagged, court, frame.timestampMs)
                target = estimator.estimate(tagged, m, frame.timestampMs, court, play)
            }
            latestTarget = target
            val rec = recorder
            rec?.record(frame, target, lastRect, tagged, court)
            if (rec != null && frame.timestampMs - lastHdMs >= 2_000) {
                lastHdMs = frame.timestampMs
                scope.launch { compositor.captureVirtualFrame(1600, 900)?.let { rec.recordHd(it) } }
            }
            val st = _state.value
            val colours = teams.teamColours()
            if (st.courtFound != (court != null) || st.teamColours != colours || st.play?.attackDir?.contentEquals(play?.attackDir) != true ||
                st.play?.possession != play?.possession
            ) {
                _state.update { it.copy(courtFound = court != null, teamColours = colours, play = play) }
            }

            if (frame.timestampMs - lastMiniMapMs >= 250) {
                lastMiniMapMs = frame.timestampMs
                val bmp = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(ByteBuffer.wrap(frame.rgba))   // ARGB_8888 is RGBA in memory
                _state.update { it.copy(miniMap = bmp, detections = dets) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Analysis failed", e)
        }
    }
}

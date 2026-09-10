package com.example.salibandystreamingapp.infrastructure.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import android.view.Surface
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.VideoFrame
import com.example.salibandystreamingapp.domain.model.VideoResolution
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject

class Camera2Adapter @Inject constructor(
    @ApplicationContext private val context: Context
) : VideoCapturePort {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var currentResolution = VideoResolution.FHD_1080P

    /** Which camera to prefer — see [VideoCapturePort.setCameraSource]. */
    private var cameraSource: CameraSource = CameraSource.AUTO

    /** Current zoom ratio; kept in sync with the active capture request. */
    private var currentZoomRatio = 1.0f
    /** Surfaces passed to the most recent [startPreview] call — needed to rebuild the request on zoom change. */
    private var activeSurfaces: List<Surface> = emptyList()

    private val _frames = MutableSharedFlow<VideoFrame>(extraBufferCapacity = 1)
    override val frames: Flow<VideoFrame> = _frames.asSharedFlow()

    override val availableResolutions: List<VideoResolution>
        get() = getCameraResolutions()

    override fun setResolution(resolution: VideoResolution) {
        currentResolution = resolution
    }

    /**
     * Open the camera and direct output to every surface in [surfaces].
     *
     * Passing a single surface (the UI [SurfaceView]) gives a live preview.
     * During streaming, pass both the preview surface **and** the GL compositor
     * surface so the camera feeds both simultaneously.
     *
     * If the full multi-surface session fails (e.g. the hardware cannot handle
     * two large PRIV streams simultaneously, which can happen in landscape where
     * both surfaces are the full 1920 × 1080), the adapter automatically retries
     * with one fewer surface (dropping the preview) so the streaming/encoder
     * surface always receives camera frames.
     */
    @SuppressLint("MissingPermission")
    override fun startPreview(surfaces: List<Surface>) {
        if (surfaces.isEmpty()) return
        activeSurfaces = surfaces
        // Close any existing session/device before reopening.
        captureSession?.close(); captureSession = null
        cameraDevice?.close();   cameraDevice   = null

        val cameraId = getActiveCameraId() ?: return
        cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                cameraDevice = camera
                openCaptureSession(camera, surfaces)
            }
            override fun onDisconnected(camera: CameraDevice) { camera.close() }
            override fun onError(camera: CameraDevice, error: Int) { camera.close() }
        }, null)
    }

    /**
     * Create a [CameraCaptureSession] for the given [surfaces].
     *
     * If [CameraCaptureSession.StateCallback.onConfigureFailed] fires (the
     * hardware cannot handle this combination of output surfaces) and there is
     * more than one surface, this method drops the *first* surface (the UI
     * preview) and retries with the remaining ones so the stream/encoder
     * surface still receives frames.
     */
    private fun openCaptureSession(camera: CameraDevice, surfaces: List<Surface>) {
        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                surfaces.forEach { addTarget(it) }
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                applyZoom(this, camera, currentZoomRatio)
            }
            camera.createCaptureSession(
                surfaces,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        session.setRepeatingRequest(requestBuilder.build(), null, null)
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(
                            "Camera2Adapter",
                            "Capture session failed with ${surfaces.size} surface(s). " +
                                if (surfaces.size > 1) "Retrying without preview surface." else "No more surfaces to try."
                        )
                        // Drop the first surface (UI preview) and retry so the
                        // streaming/encoder surface keeps receiving camera frames.
                        if (surfaces.size > 1) openCaptureSession(camera, surfaces.drop(1))
                    }
                },
                null
            )
        } catch (e: Exception) {
            Log.e("Camera2Adapter", "openCaptureSession threw: ${e.message}")
            if (surfaces.size > 1) openCaptureSession(camera, surfaces.drop(1))
        }
    }

    override fun stopPreview() {
        captureSession?.close(); captureSession = null
        cameraDevice?.close();   cameraDevice   = null
    }

    override fun setCameraSource(source: CameraSource) {
        cameraSource = source
    }

    override fun getAvailableCameras(): List<CameraOption> {
        val ids = try { cameraManager.cameraIdList } catch (_: Exception) { return emptyList() }
        return ids.mapNotNull { id -> cameraOptionFor(id) }
    }

    private fun cameraOptionFor(id: String): CameraOption? {
        val facing = try {
            cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
        } catch (_: Exception) {
            null
        } ?: return null
        val source = facingToSource(facing) ?: return null
        val label = when (source) {
            CameraSource.BUILT_IN_BACK  -> "Back camera"
            CameraSource.BUILT_IN_FRONT -> "Front camera"
            CameraSource.EXTERNAL       -> "External (USB) camera"
            CameraSource.AUTO           -> return null // AUTO is a preference, never a real facing
        }
        return CameraOption(id = id, source = source, label = label)
    }

    private fun facingToSource(facing: Int): CameraSource? = when (facing) {
        CameraCharacteristics.LENS_FACING_BACK     -> CameraSource.BUILT_IN_BACK
        CameraCharacteristics.LENS_FACING_FRONT    -> CameraSource.BUILT_IN_FRONT
        CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraSource.EXTERNAL
        else -> null
    }

    private fun idsFacing(ids: Array<String>, source: CameraSource): List<String> =
        ids.filter { id ->
            val facing = try {
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            } catch (_: Exception) {
                null
            }
            facing != null && facingToSource(facing) == source
        }

    /**
     * Returns the camera ID to actually open, honouring [cameraSource]:
     *  - [CameraSource.EXTERNAL]: the connected USB/UVC camera, if any.
     *  - [CameraSource.BUILT_IN_BACK] / [CameraSource.BUILT_IN_FRONT]: that
     *    built-in lens specifically.
     *  - [CameraSource.AUTO] (default): the external camera if one is
     *    currently connected, otherwise the back camera.
     * Each case falls back through back → front → "any camera" so streaming
     * still starts on hardware missing the preferred camera, rather than
     * failing outright. Returns null only if no camera exists at all.
     */
    private fun getActiveCameraId(): String? {
        val ids = try { cameraManager.cameraIdList } catch (_: Exception) { return null }
        if (ids.isEmpty()) return null

        fun firstOf(source: CameraSource) = idsFacing(ids, source).firstOrNull()

        val preferred = when (cameraSource) {
            CameraSource.EXTERNAL       -> firstOf(CameraSource.EXTERNAL)
            CameraSource.BUILT_IN_FRONT -> firstOf(CameraSource.BUILT_IN_FRONT)
            CameraSource.BUILT_IN_BACK  -> firstOf(CameraSource.BUILT_IN_BACK)
            CameraSource.AUTO           -> firstOf(CameraSource.EXTERNAL)
        }

        return preferred
            ?: firstOf(CameraSource.BUILT_IN_BACK)
            ?: firstOf(CameraSource.BUILT_IN_FRONT)
            ?: ids.firstOrNull()
    }

    /**
     * Returns the CCW rotation (0 / 90 / 180 / 270) the GL compositor must
     * apply so that the encoded frame appears upright when streamed.
     *
     * **Why sensorOrientation alone is sufficient**
     *
     * [SurfaceTexture.getTransformMatrix] only does a Y-flip plus crop-rect
     * adjustment — it never corrects for the camera sensor's physical mounting
     * angle. The sensor's pixel-array layout is therefore ALWAYS rotated by
     * [CameraCharacteristics.SENSOR_ORIENTATION] degrees relative to the
     * device's display, regardless of how the user is currently holding the
     * phone. Applying `sensorOrientation` CCW rotation in the GL compositor
     * un-does that fixed hardware offset in every orientation.
     *
     * In other words: device orientation changes *what scene content* the
     * sensor captures, but it does not change the sensor-to-pixel-array
     * coordinate mapping — so no display-rotation term is needed.
     *
     * Example (typical back-camera, sensorOrientation = 90):
     *   Portrait  → 90° CCW  (scene appears upright in the 1920 × 1080 frame)
     *   Landscape → 90° CCW  (same correction; sensor layout unchanged)
     */
    override fun getVideoRotationDegrees(): Int = try {
        val cameraId = getActiveCameraId() ?: return 0
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
    } catch (_: Exception) {
        // Fallback: return 0 if camera metadata is unavailable. A safe
        // default is better than crashing and preventing the stream from
        // starting (stream will run but may appear rotated on that device).
        0
    }

    override fun getMaxZoomRatio(): Float = try {
        val cameraId = getActiveCameraId() ?: return 1.0f
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
    } catch (_: Exception) { 1.0f }

    override fun setZoomRatio(ratio: Float) {
        val clamped = ratio.coerceIn(1.0f, getMaxZoomRatio())
        currentZoomRatio = clamped
        // Update the repeating request on the open session without reopening the camera.
        val session = captureSession ?: return
        val camera  = cameraDevice  ?: return
        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                activeSurfaces.forEach { addTarget(it) }
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                applyZoom(this, camera, clamped)
            }
            session.setRepeatingRequest(requestBuilder.build(), null, null)
        } catch (e: Exception) {
            Log.w("Camera2Adapter", "setZoomRatio failed: ${e.message}")
        }
    }

    /**
     * Apply [ratio] to [builder] using [CaptureRequest.CONTROL_ZOOM_RATIO] on API 30+
     * or by cropping [CaptureRequest.SCALER_CROP_REGION] on older devices.
     */
    private fun applyZoom(builder: CaptureRequest.Builder, camera: CameraDevice, ratio: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30+: direct zoom ratio control — simplest and most accurate.
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, ratio)
        } else {
            // Older API: manually crop the sensor active array to simulate zoom.
            try {
                val cameraId = getActiveCameraId() ?: return
                val characteristics = cameraManager.getCameraCharacteristics(cameraId)
                val sensorArray = characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE
                ) ?: return
                val cropW = (sensorArray.width()  / ratio).toInt()
                val cropH = (sensorArray.height() / ratio).toInt()
                val cropX = (sensorArray.width()  - cropW) / 2
                val cropY = (sensorArray.height() - cropH) / 2
                builder.set(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(cropX, cropY, cropX + cropW, cropY + cropH)
                )
            } catch (e: Exception) {
                Log.w("Camera2Adapter", "applyZoom crop fallback failed: ${e.message}")
            }
        }
    }

    private fun getCameraResolutions(): List<VideoResolution> {
        val cameraId = getActiveCameraId() ?: return emptyList()
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        return streamConfigMap
            ?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?.map { VideoResolutionMapper.fromAndroidSize(it) }
            ?: emptyList()
    }
}

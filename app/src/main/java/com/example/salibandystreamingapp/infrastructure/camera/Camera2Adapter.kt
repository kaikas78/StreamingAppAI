package com.example.salibandystreamingapp.infrastructure.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.view.Surface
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
        // Close any existing session/device before reopening.
        captureSession?.close(); captureSession = null
        cameraDevice?.close();   cameraDevice   = null

        val cameraId = getBackCameraId() ?: return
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

    /**
     * Returns a usable camera ID:
     *  1. Back-facing (preferred for streaming)
     *  2. Front-facing (common on Android emulators that only expose a virtual front camera)
     *  3. Any available camera as a last resort
     *  Returns null if no cameras exist or the camera list cannot be read.
     */
    private fun getBackCameraId(): String? {
        val ids = try { cameraManager.cameraIdList } catch (_: Exception) { return null }
        return ids.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        } ?: ids.firstOrNull()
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
        val cameraId = getBackCameraId() ?: return 0
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
    } catch (_: Exception) {
        // Fallback: return 0 if camera metadata is unavailable. A safe
        // default is better than crashing and preventing the stream from
        // starting (stream will run but may appear rotated on that device).
        0
    }

    private fun getCameraResolutions(): List<VideoResolution> {
        val cameraId = getBackCameraId() ?: return emptyList()
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        return streamConfigMap
            ?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?.map { VideoResolutionMapper.fromAndroidSize(it) }
            ?: emptyList()
    }
}

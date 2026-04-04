package com.example.trainingapplication.infrastructure.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.view.Surface
import com.example.trainingapplication.domain.model.VideoFrame
import com.example.trainingapplication.domain.model.VideoResolution
import com.example.trainingapplication.domain.port.outbound.VideoCapturePort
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

    @SuppressLint("MissingPermission")
    override fun startPreview(surface: Surface) {
        val cameraId = getBackCameraId() ?: return
        cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                cameraDevice = camera
                val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                requestBuilder.addTarget(surface)
                requestBuilder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
                camera.createCaptureSession(
                    listOf(surface),
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            captureSession = session
                            session.setRepeatingRequest(requestBuilder.build(), null, null)
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {}
                    },
                    null
                )
            }

            override fun onDisconnected(camera: CameraDevice) { camera.close() }
            override fun onError(camera: CameraDevice, error: Int) { camera.close() }
        }, null)
    }

    override fun stopPreview() {
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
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

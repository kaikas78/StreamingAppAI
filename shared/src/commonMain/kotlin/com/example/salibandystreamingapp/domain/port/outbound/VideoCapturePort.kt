package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.platform.PlatformSurface
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.VideoFrame
import com.example.salibandystreamingapp.domain.model.VideoResolution
import kotlinx.coroutines.flow.Flow

interface VideoCapturePort {
    /**
     * Start the camera and direct output to every surface in [surfaces].
     * Typical streaming use: pass both the UI preview surface and the
     * encoder's input surface so the camera feeds both simultaneously.
     */
    fun startPreview(surfaces: List<PlatformSurface>)

    /** Convenience overload for single-surface preview (e.g. preview-only mode). */
    fun startPreview(surface: PlatformSurface) = startPreview(listOf(surface))

    fun stopPreview()
    val frames: Flow<VideoFrame>
    val availableResolutions: List<VideoResolution>
    fun setResolution(resolution: VideoResolution)

    /**
     * Returns the clockwise degrees (0, 90, 180, or 270) by which the video
     * frame must be rotated to appear upright on screen in the device's
     * *current* display orientation.
     *
     * The value accounts for both the camera sensor's physical mounting angle
     * ([CameraCharacteristics.SENSOR_ORIENTATION]) and the device's current
     * display rotation (the device's current display rotation).
     *
     * Pass this value to [OverlayRendererPort.initialize] so the GL compositor
     * can apply the matching rotation to every encoded frame.
     */
    fun getVideoRotationDegrees(): Int

    /**
     * Returns the maximum digital zoom ratio supported by the active camera.
     * Returns 1.0 if zoom is not supported or camera metadata is unavailable.
     */
    fun getMaxZoomRatio(): Float

    /**
     * Apply a zoom ratio to the active capture session.
     * [ratio] is clamped to [1.0, getMaxZoomRatio()] before use.
     * No-op if no capture session is currently open.
     */
    fun setZoomRatio(ratio: Float)

    /**
     * Cameras Camera2 currently reports as available on this device — the
     * built-in back/front camera(s) plus any external (USB/UVC) camera that
     * is plugged in right now. Not observed as a stream: call again after a
     * camera is connected/disconnected (e.g. when a settings screen becomes
     * visible again) to get a fresh list.
     */
    fun getAvailableCameras(): List<CameraOption>

    /**
     * Which camera [startPreview] should use going forward. Takes effect the
     * next time the camera is (re)opened — it does not hot-swap a camera
     * that's already open. [CameraSource.AUTO] (the default) prefers a
     * currently-connected external camera and falls back to the built-in
     * back camera when none is connected.
     */
    fun setCameraSource(source: CameraSource)
}

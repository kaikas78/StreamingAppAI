package com.example.salibandystreamingapp.infrastructure.camera

import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
import android.view.Surface
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.VideoResolution
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.UVCCamera
import com.serenegiant.utils.UVCUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Talks to a USB/UVC (USB Video Class) webcam directly over Android's USB
 * Host API, via the `com.herohan:UVCAndroid` library
 * (https://github.com/shiyinghan/UVCAndroid, package `com.herohan.uvcapp` /
 * `com.serenegiant.usb`).
 *
 * This exists specifically because [Camera2Adapter]'s [CameraSource.EXTERNAL]
 * support — which asks the phone's own Camera2 camera HAL "what cameras
 * exist" — only ever sees a USB camera on the small subset of phones whose
 * manufacturer built USB/UVC hot-plug support into their camera stack (this
 * is standard Android behaviour, exposed as
 * [android.hardware.camera2.CameraCharacteristics.LENS_FACING_EXTERNAL], but
 * most phones simply never report a plugged-in USB camera that way, even
 * though the camera itself works fine at the USB/kernel level). This class
 * bypasses Camera2 entirely for the USB camera and drives the device
 * directly, which works on any phone with USB Host ("OTG") support — nearly
 * all of them — regardless of what its camera HAL does or doesn't support.
 * [Camera2Adapter] composes this class and falls back to it only when
 * Camera2 itself reports no `LENS_FACING_EXTERNAL` device.
 *
 * [CameraHelper] (this library's high-level helper) handles USB device
 * attach/detach and the Android "Allow app to access USB device?" permission
 * dialog internally via its own `USBMonitor` — the *first* time a given USB
 * camera is plugged in and used, the operator will see that system dialog
 * once; this class cannot skip it, since it's the OS's own USB permission
 * model, the same as for any app talking to any USB accessory.
 *
 * Lives for the whole app process (Hilt singleton), and registers its
 * [ICameraHelper.StateCallback] immediately on construction, so a USB camera
 * that's already plugged in when the app starts is discovered — and, once
 * permission is granted, opened — well before the operator opens the
 * streaming screen. By the time [startPreview] is actually called (when
 * streaming starts), the camera is typically already open and just waiting
 * for output surfaces.
 */
@Singleton
class UsbUvcCameraAdapter @Inject constructor(
    @ApplicationContext context: Context
) {
    private val cameraHelper: ICameraHelper = run {
        UVCUtils.init(context)
        CameraHelper()
    }

    /** True once [ICameraHelper.StateCallback.onCameraOpen] has fired for the currently selected device. */
    @Volatile
    private var isCameraOpen = false

    /** Surfaces requested via [startPreview] before the camera finished opening; applied once it does. */
    private var pendingSurfaces: List<Surface>? = null

    /** Surfaces currently registered with [cameraHelper] via [ICameraHelper.addSurface]. */
    private var activeSurfaces: List<Surface> = emptyList()

    private val stateCallback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            Log.d(TAG, "USB camera attached: ${device.deviceName}")
            cameraHelper.selectDevice(device)
        }

        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            cameraHelper.openCamera()
        }

        override fun onCameraOpen(device: UsbDevice) {
            Log.d(TAG, "USB camera opened: ${device.deviceName}")
            applyBestCaptureMode()
            isCameraOpen = true
            applyPendingSurfaces()
        }

        override fun onCameraClose(device: UsbDevice) {
            isCameraOpen = false
        }

        override fun onDeviceClose(device: UsbDevice) {
            // no-op
        }

        override fun onDetach(device: UsbDevice) {
            Log.d(TAG, "USB camera detached: ${device.deviceName}")
            isCameraOpen = false
            activeSurfaces = emptyList()
        }

        override fun onCancel(device: UsbDevice) {
            // The operator declined the "Allow app to access USB device?" dialog.
            Log.d(TAG, "USB camera permission denied: ${device.deviceName}")
            isCameraOpen = false
        }
    }

    init {
        cameraHelper.setStateCallback(stateCallback)
    }

    /** True if at least one USB/UVC camera is currently plugged in (regardless of permission/open state). */
    fun hasConnectedDevice(): Boolean = !cameraHelper.getDeviceList().isNullOrEmpty()

    /** A [CameraOption] describing the connected USB camera, or null if none is plugged in right now. */
    fun getCameraOption(): CameraOption? =
        if (hasConnectedDevice()) {
            CameraOption(
                id = USB_CAMERA_OPTION_ID,
                source = CameraSource.EXTERNAL,
                label = activeModeDescription()
                    ?.let { "External (USB) camera · $it" }
                    ?: "External (USB) camera",
            )
        } else {
            null
        }

    /**
     * Direct output to every surface in [surfaces], mirroring
     * [com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort.startPreview].
     * If the camera hasn't finished its attach/permission/open handshake yet
     * (or none is connected at all), [surfaces] is remembered and applied by
     * [onCameraOpen] once/if that finishes — this is a silent no-op rather
     * than a failure, same as [Camera2Adapter.startPreview] when no camera ID
     * is available.
     */
    fun startPreview(surfaces: List<Surface>) {
        pendingSurfaces = surfaces
        if (isCameraOpen) applyPendingSurfaces()
    }

    fun stopPreview() {
        activeSurfaces.forEach { surface -> runCatching { cameraHelper.removeSurface(surface) } }
        activeSurfaces = emptyList()
        pendingSurfaces = null
        runCatching { cameraHelper.stopPreview() }
        // Deliberately does NOT call closeCamera()/release(): keeping the USB
        // device open across stop/start avoids re-running the UVC negotiation
        // handshake (and, on some phones, re-showing the USB permission
        // dialog) every time the operator starts or stops a stream. The
        // device is only actually released if it's physically unplugged
        // (see onDetach below).
    }

    fun getSupportedResolutions(): List<VideoResolution> =
        cameraHelper.getSupportedSizeList()
            ?.map { VideoResolution(it.width, it.height) }
            ?.distinct()
            ?: emptyList()

    fun setResolution(resolution: VideoResolution) {
        val match = cameraHelper.getSupportedSizeList()
            ?.firstOrNull { it.width == resolution.width && it.height == resolution.height }
        if (match != null) {
            cameraHelper.setPreviewSize(match)
        } else {
            Log.w(TAG, "setResolution: no matching UVC size for ${resolution.width}x${resolution.height}")
        }
    }

    /**
     * Unlike a built-in lens, a USB camera has no fixed mounting angle
     * relative to the phone — it's handheld or tripod-mounted independently
     * of the device running this app. There's no sensor-orientation value to
     * correct for, so this always returns 0; the operator is expected to
     * physically orient the camera so its output already appears upright.
     */
    fun getVideoRotationDegrees(): Int = 0

    /** Maximum zoom ratio the connected UVC camera's absolute-zoom control reports, or 1.0 if unsupported/unavailable. */
    fun getMaxZoomRatio(): Float {
        val limits = absoluteZoomLimits() ?: return 1.0f
        val (min, max) = limits
        if (min <= 0) return 1.0f
        return (max.toFloat() / min.toFloat()).coerceAtLeast(1.0f)
    }

    /** Apply [ratio] (clamped to [1.0, getMaxZoomRatio()]) via the UVC absolute-zoom control. No-op if unsupported. */
    fun setZoomRatio(ratio: Float) {
        val control = runCatching { cameraHelper.getUVCControl() }.getOrNull() ?: return
        val limits = absoluteZoomLimits() ?: return
        val (min, max) = limits
        if (min <= 0) return
        val maxRatio = (max.toFloat() / min.toFloat()).coerceAtLeast(1.0f)
        val clampedRatio = ratio.coerceIn(1.0f, maxRatio)
        val zoomValue = (min * clampedRatio).toInt().coerceIn(min, max)
        runCatching { control.setZoomAbsolute(zoomValue) }
    }

    /** Returns (min, max) absolute zoom, or null if the connected camera/control doesn't support it. */
    private fun absoluteZoomLimits(): Pair<Int, Int>? {
        val control = runCatching { cameraHelper.getUVCControl() }.getOrNull() ?: return null
        return runCatching {
            if (!control.isZoomAbsoluteEnable()) return@runCatching null
            val limits = control.updateZoomAbsoluteLimit() // [min, max, default]
            if (limits == null || limits.size < 2) null else limits[0] to limits[1]
        }.getOrNull()
    }

    /**
     * Picks the USB camera's capture mode explicitly instead of leaving it to
     * the library. Left alone, UVCAndroid opens the camera at the largest
     * MJPEG size it reports, at whatever frame rate the camera lists as that
     * size's default, which is not necessarily the stream's 1920×1080 @ 30 fps.
     * Choosing the mode here makes the external camera's picture as close to
     * the encoder's own format as the device allows.
     *
     * Preference order:
     * 1. MJPEG over uncompressed (YUYV): uncompressed 1080p doesn't fit USB 2.0
     *    bandwidth at a usable frame rate, so cameras offer it only at a few fps.
     * 2. Exactly the encoder resolution (1920×1080).
     * 3. Otherwise the largest size that is no bigger than the encoder output
     *    (no point paying USB bandwidth for pixels the stream throws away),
     *    or, if every size is bigger, the smallest of those.
     * 4. 30 fps if the mode supports it, else the highest rate up to 30.
     *
     * Called from onCameraOpen, before any preview starts. Failures are logged
     * and leave the library's own choice in place.
     */
    private fun applyBestCaptureMode() {
        val sizes = runCatching { cameraHelper.getSupportedSizeList() }.getOrNull().orEmpty()
        if (sizes.isEmpty()) return
        Log.d(TAG, "USB camera modes: $sizes")

        val target = EncoderConfig().resolution
        val targetFps = EncoderConfig().frameRate
        val mjpeg = sizes.filter { it.type == UVCCamera.UVC_VS_FRAME_MJPEG }
        val candidates = mjpeg.ifEmpty { sizes }
        val targetArea = target.width * target.height

        val chosen = candidates.firstOrNull { it.width == target.width && it.height == target.height }
            ?: candidates.filter { it.width * it.height <= targetArea }.maxByOrNull { it.width * it.height }
            ?: candidates.minByOrNull { it.width * it.height }
            ?: return

        val fpsOptions = (chosen.fpsList.orEmpty() + chosen.fps).filter { it > 0 }.distinct()
        val chosenFps = when {
            targetFps in fpsOptions -> targetFps
            fpsOptions.any { it < targetFps } -> fpsOptions.filter { it < targetFps }.max()
            fpsOptions.isNotEmpty() -> fpsOptions.min()
            else -> chosen.fps
        }
        val mode = chosen.clone().apply { fps = chosenFps }

        runCatching { cameraHelper.setPreviewSize(mode) }
            .onSuccess { Log.i(TAG, "USB camera capture mode set to $mode") }
            .onFailure { e -> Log.w(TAG, "Could not set USB camera mode $mode", e) }
    }

    /** E.g. "1920×1080 MJPEG 30 fps" for the mode the USB camera is running in, or null if unknown. */
    private fun activeModeDescription(): String? {
        if (!isCameraOpen) return null
        val size = runCatching { cameraHelper.getPreviewSize() }.getOrNull() ?: return null
        val format = when (size.type) {
            UVCCamera.UVC_VS_FRAME_MJPEG -> "MJPEG"
            UVCCamera.UVC_VS_FRAME_UNCOMPRESSED -> "YUYV"
            else -> "type ${size.type}"
        }
        return "${size.width}×${size.height} $format ${size.fps} fps"
    }

    private fun applyPendingSurfaces() {
        val surfaces = pendingSurfaces ?: return
        pendingSurfaces = null
        // isRecordable=true for every surface: this app always passes either a
        // plain UI preview Surface or the GL compositor's encoder-facing one,
        // and a "recordable" EGL surface config is a strict superset of what a
        // plain preview surface needs — this errs toward the setting the
        // encoder-facing surface actually requires. Verify on a real device
        // that the on-screen preview still renders cleanly with this set.
        surfaces.forEach { surface -> runCatching { cameraHelper.addSurface(surface, true) } }
        activeSurfaces = surfaces
        runCatching { cameraHelper.startPreview() }
    }

    companion object {
        private const val TAG = "UsbUvcCameraAdapter"
        private const val USB_CAMERA_OPTION_ID = "usb-uvc-camera"
    }
}

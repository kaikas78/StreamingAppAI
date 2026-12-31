package com.example.salibandystreamingapp.domain.panorama

/** Which cameras the panorama is built from. */
enum class CameraSetup {
    /** This phone + a second phone running the "Camera phone" screen (TCP link). */
    TWO_PHONES,

    /** One wide-angle action camera alone; the AI crops the virtual camera out of it. */
    ACTION_CAM,

    /** Action camera as the main view + a phone camera as the helper. */
    ACTION_CAM_PLUS_PHONE,
}

/** How the action camera's picture reaches this phone. */
enum class ActionCamLink {
    /** HDMI out → HDMI-to-USB capture adapter (UVC) → this phone's USB-C port. Best quality, lowest delay. */
    HDMI,

    /** The camera's own WiFi hotspot: RTSP or MJPEG live view. Lower resolution, ~0.5–1 s delay. */
    WIFI,
}

/**
 * The operator's camera choice, and how it maps onto the compositor's two camera slots.
 *
 * The compositor has a "main" slot (fed by this phone's camera pipeline: the built-in
 * camera, or a USB/UVC camera such as an HDMI capture adapter) and a "remote" slot (fed
 * by a decoder: the camera phone over TCP, or an action camera's WiFi stream).
 *
 * | setup                 | link | main slot      | remote slot        |
 * |-----------------------|------|----------------|--------------------|
 * | TWO_PHONES            | –    | phone camera   | camera phone (TCP) |
 * | ACTION_CAM            | HDMI | USB (action)   | –                  |
 * | ACTION_CAM            | WIFI | – (*)          | action cam WiFi    |
 * | ACTION_CAM_PLUS_PHONE | HDMI | USB (action)   | camera phone (TCP) |
 * | ACTION_CAM_PLUS_PHONE | WIFI | phone camera   | action cam WiFi    |
 *
 * (*) This phone's camera still runs because its frames drive the compositor's render
 * loop, but it isn't shown.
 */
data class CameraRig(
    val setup: CameraSetup = CameraSetup.TWO_PHONES,
    val link: ActionCamLink = ActionCamLink.WIFI,
    /** Action camera live-view URL (rtsp://… or http://…); blank = find it automatically. */
    val actionCamUrl: String = "",
    /** Action camera's horizontal field of view across the frame width. */
    val actionCamHfovDeg: Float = DEFAULT_ACTION_HFOV,
    /** True for the raw fisheye picture; false if the camera's own distortion correction is on. */
    val actionCamFisheye: Boolean = true,
) {
    enum class MainSlot { PHONE_CAMERA, USB_CAMERA, NONE }
    enum class RemoteSlot { CAMERA_PHONE, ACTION_CAM_WIFI, NONE }

    val mainSlot: MainSlot
        get() = when (setup) {
            CameraSetup.TWO_PHONES -> MainSlot.PHONE_CAMERA
            CameraSetup.ACTION_CAM -> if (link == ActionCamLink.HDMI) MainSlot.USB_CAMERA else MainSlot.NONE
            CameraSetup.ACTION_CAM_PLUS_PHONE ->
                if (link == ActionCamLink.HDMI) MainSlot.USB_CAMERA else MainSlot.PHONE_CAMERA
        }

    val remoteSlot: RemoteSlot
        get() = when (setup) {
            CameraSetup.TWO_PHONES -> RemoteSlot.CAMERA_PHONE
            CameraSetup.ACTION_CAM -> if (link == ActionCamLink.HDMI) RemoteSlot.NONE else RemoteSlot.ACTION_CAM_WIFI
            CameraSetup.ACTION_CAM_PLUS_PHONE ->
                if (link == ActionCamLink.HDMI) RemoteSlot.CAMERA_PHONE else RemoteSlot.ACTION_CAM_WIFI
        }

    /** Only one camera: no seam, no alignment. */
    val isSingleCamera: Boolean get() = mainSlot == MainSlot.NONE || remoteSlot == RemoteSlot.NONE

    /** The main slot must be the USB (HDMI capture) camera. */
    val needsUsbCamera: Boolean get() = mainSlot == MainSlot.USB_CAMERA

    private val mainIsAction get() = mainSlot == MainSlot.USB_CAMERA
    private val remoteIsAction get() = remoteSlot == RemoteSlot.ACTION_CAM_WIFI
    private val actionLens get() = if (actionCamFisheye) LensType.FISHEYE else LensType.RECTILINEAR

    /**
     * Effective compositor parameters: the saved calibration [base] (angle between the
     * cameras, tilt, roll, rotation, gain, and the phone camera's FOV in
     * [PanoramaParams.hfovDeg]) with each slot's lens, FOV and on/off set for this rig.
     */
    fun applyTo(base: PanoramaParams): PanoramaParams {
        val phoneHfov = base.hfovDeg
        return base.copy(
            hfovDeg = if (mainIsAction) actionCamHfovDeg else phoneHfov,
            mainLens = if (mainIsAction) actionLens else LensType.RECTILINEAR,
            remoteHfovDeg = if (remoteIsAction) actionCamHfovDeg else phoneHfov,
            remoteLens = if (remoteIsAction) actionLens else LensType.RECTILINEAR,
            mainEnabled = mainSlot != MainSlot.NONE,
            remoteEnabled = remoteSlot != RemoteSlot.NONE,
        )
    }

    /**
     * Inverse of [applyTo] for edits made on the effective parameters (panel sliders,
     * auto-align): returns the calibration to save and the rig with any changed action
     * camera FOV. The phone FOV is taken from whichever slot holds a phone.
     */
    fun split(effective: PanoramaParams, oldBase: PanoramaParams): Pair<PanoramaParams, CameraRig> {
        val phoneHfov = when {
            mainSlot == MainSlot.PHONE_CAMERA -> effective.hfovDeg
            remoteSlot == RemoteSlot.CAMERA_PHONE -> effective.remoteHfovDeg.takeIf { it > 0f } ?: effective.hfovDeg
            else -> oldBase.hfovDeg
        }
        val actionHfov = when {
            mainIsAction -> effective.hfovDeg
            remoteIsAction -> effective.remoteHfovDeg.takeIf { it > 0f } ?: actionCamHfovDeg
            else -> actionCamHfovDeg
        }
        val base = effective.copy(
            hfovDeg = phoneHfov,
            mainLens = LensType.RECTILINEAR, remoteLens = LensType.RECTILINEAR,
            remoteHfovDeg = 0f, mainEnabled = true, remoteEnabled = true,
        )
        return base to copy(actionCamHfovDeg = actionHfov)
    }

    companion object {
        /** A "170°" action camera is usually ~150° across the width (170° is the diagonal). */
        const val DEFAULT_ACTION_HFOV = 150f
    }
}

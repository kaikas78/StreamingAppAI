package com.example.salibandystreamingapp.domain.model

/**
 * Which camera the app should try to stream from.
 *
 * [EXTERNAL] targets a USB/UVC video camera connected via a USB-C OTG
 * adapter, via either of two mechanisms, tried in this order (see
 * [com.example.salibandystreamingapp.infrastructure.camera.Camera2Adapter]):
 *
 *  1. Camera2's own external-camera support: Android exposes such a camera
 *     as a device whose [android.hardware.camera2.CameraCharacteristics.LENS_FACING]
 *     is `LENS_FACING_EXTERNAL` — standard Camera2 behaviour, but only a
 *     minority of phones' camera stacks actually surface a connected USB
 *     camera this way; support varies by manufacturer and Android version.
 *  2. A direct-USB UVC driver (see
 *     [com.example.salibandystreamingapp.infrastructure.camera.UsbUvcCameraAdapter]),
 *     used automatically as a fallback whenever Camera2 doesn't see the
 *     camera itself. This works on essentially any phone with USB Host
 *     ("OTG") support, since it talks to the camera directly rather than
 *     relying on the phone's camera HAL to know about it. The only phones
 *     this still can't help are ones with no USB Host support at all.
 *
 * [AUTO] prefers a currently-connected external camera (via either mechanism
 * above) and falls back to the built-in back camera when none is connected —
 * this is the default so a USB camera "just works" when plugged in without
 * the operator having to change a setting first.
 */
enum class CameraSource {
    AUTO,
    BUILT_IN_BACK,
    BUILT_IN_FRONT,
    EXTERNAL,
}

/**
 * One camera Camera2 currently reports as present on this device — either a
 * built-in lens or a connected external (USB/UVC) camera.
 */
data class CameraOption(
    val id: String,
    val source: CameraSource,
    /** Human-readable label for the camera picker, e.g. "External (USB) camera". */
    val label: String,
)

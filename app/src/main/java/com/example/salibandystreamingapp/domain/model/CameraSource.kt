package com.example.salibandystreamingapp.domain.model

/**
 * Which camera the app should try to stream from.
 *
 * [EXTERNAL] targets a USB/UVC video camera connected via a USB-C OTG
 * adapter. Android exposes such a camera through the Camera2 API as a device
 * whose [android.hardware.camera2.CameraCharacteristics.LENS_FACING] is
 * `LENS_FACING_EXTERNAL` — this is standard Camera2 behaviour, not a
 * third-party integration, but *whether* a given phone's camera HAL actually
 * surfaces a connected USB camera this way varies by manufacturer and Android
 * version. If none shows up in the camera picker in Settings after plugging
 * one in, that phone's camera stack doesn't support it and there is no
 * app-level workaround.
 *
 * [AUTO] prefers a currently-connected external camera and falls back to the
 * built-in back camera when none is connected — this is the default so a USB
 * camera "just works" when plugged in without the operator having to change
 * a setting first.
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

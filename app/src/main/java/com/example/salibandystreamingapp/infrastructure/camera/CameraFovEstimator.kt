package com.example.salibandystreamingapp.infrastructure.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.atan

/**
 * Estimates the horizontal field of view of the back camera's video output from
 * Camera2 metadata (physical sensor width + shortest focal length).
 *
 * A 16:9 video output normally uses the full sensor width and crops the height,
 * so the sensor-width HFOV is a good first guess. It only seeds the panorama's
 * FOV slider; the operator fine-tunes it while aligning the seam.
 */
@Singleton
class CameraFovEstimator @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun backCameraHfovDeg(): Float? = runCatching {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return@runCatching null
        val ch = cm.getCameraCharacteristics(id)
        val sensor = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return@runCatching null
        val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: return@runCatching null
        if (focal <= 0f) return@runCatching null
        val longSide = maxOf(sensor.width, sensor.height)
        Math.toDegrees(2.0 * atan(longSide / (2.0 * focal))).toFloat()
    }.getOrNull()
}

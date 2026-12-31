package com.example.salibandystreamingapp.domain.panorama

/**
 * Calibration of the two-phone panorama rig (both phones on one tripod, landscape,
 * side by side, sharing roughly the same optical centre — see
 * specs/features/panorama-virtual-camera.md).
 *
 * Because the two cameras only differ by rotation, these few numbers fully describe
 * the stitch. The same values drive both [PanoramaGeometry] (Kotlin, used by tests
 * and the AI) and the compositor's stitching shader, so the two never disagree.
 */
data class PanoramaParams(
    /** Horizontal field of view of each camera's 16:9 output, in degrees. */
    val hfovDeg: Float = 70f,
    /** Width / height of each camera frame (16:9 = 1.777…). */
    val cameraAspect: Float = 16f / 9f,
    /** Angle between the two phones' viewing directions, in degrees. Overlap = hfov − yawSeparation. */
    val yawSeparationDeg: Float = 50f,
    /** True when the main (streaming) phone films the LEFT half of the court. */
    val mainIsLeft: Boolean = true,
    /** Fine trim: how much the remote phone looks up (+) / down (−) relative to the main phone. */
    val remotePitchDeg: Float = 0f,
    /** Fine trim: roll of the remote phone relative to the main phone (+ = counter-clockwise). */
    val remoteRollDeg: Float = 0f,
    /** Rotation (0/90/180/270, CW) needed to make the main camera frame upright. */
    val mainRotationDeg: Int = 0,
    /** Rotation (0/90/180/270, CW) needed to make the remote camera frame upright (sent by the camera phone). */
    val remoteRotationDeg: Int = 0,
    /**
     * Width of the seam blend. Where both cameras see a point, each pixel comes from the
     * camera it's more central in, and only a narrow band around the middle of the
     * overlap is blended (|x_remote| − |x_main| within ±featherFraction, camera x in −1..1).
     * Narrow = no double images even if the calibration is slightly off.
     */
    val featherFraction: Float = 0.06f,
    /** Brightness multiplier for the remote camera so both halves match (set by auto-align). */
    val remoteGain: Float = 1f,
    /** Lens of the main slot (this phone's camera, or a USB/HDMI action camera). */
    val mainLens: LensType = LensType.RECTILINEAR,
    /** Lens of the remote slot (camera phone, or an action camera over WiFi). */
    val remoteLens: LensType = LensType.RECTILINEAR,
    /** Horizontal FOV of the remote slot in degrees; 0 = same as [hfovDeg]. */
    val remoteHfovDeg: Float = 0f,
    /** False when the setup has no camera in the main slot (WiFi action camera alone). */
    val mainEnabled: Boolean = true,
    /** False when the setup has no camera in the remote slot (action camera alone on USB/HDMI). */
    val remoteEnabled: Boolean = true,
)

/**
 * How a camera maps directions to pixels.
 * - [RECTILINEAR]: phones (straight lines stay straight), pixel ∝ tan(angle).
 * - [FISHEYE]: action cameras with a ~150–170° lens, equidistant model, pixel ∝ angle.
 *   If the action camera's own "distortion correction" is turned on, use RECTILINEAR.
 */
enum class LensType { RECTILINEAR, FISHEYE }

/**
 * The virtual camera: a crop window in panorama coordinates (0..1, origin top-left).
 * [widthFraction]/[heightFraction] are the crop's size as fractions of the panorama.
 */
data class VirtualCameraRect(
    val centerX: Float,
    val centerY: Float,
    val widthFraction: Float,
    val heightFraction: Float,
) {
    val left: Float get() = centerX - widthFraction / 2f
    val top: Float get() = centerY - heightFraction / 2f
    val right: Float get() = centerX + widthFraction / 2f
    val bottom: Float get() = centerY + heightFraction / 2f

    companion object {
        val FULL = VirtualCameraRect(0.5f, 0.5f, 1f, 1f)
    }
}

/**
 * A small, full-panorama RGBA image (rows top-down, 4 bytes per pixel) read back
 * from the compositor for the AI and the operator mini-map.
 */
class AnalysisFrame(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val timestampMs: Long,
)

enum class DetectionKind { PERSON, BALL }

/** One detected object; box centre and size are normalised panorama coordinates (0..1, top-left origin). */
data class Detection(
    val kind: DetectionKind,
    val confidence: Float,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    /** Team from jersey colour (0 or 1), −1 = unknown / referee / goalie. Set by [TeamColourClassifier]. */
    val team: Int = -1,
)

/** Activity profile from [MotionActivityAnalyzer]: per-column motion energy over the court band. */
class MotionProfile(
    val columnEnergy: FloatArray,
    val totalEnergy: Float,
)

enum class FocusSource { BALL, PLAYERS, MOTION, MANUAL }

/** Where the virtual camera should look, and how wide it should frame. */
data class FocusTarget(
    val x: Float,
    val y: Float,
    val widthFraction: Float,
    val source: FocusSource,
)

enum class RemoteCameraState { IDLE, WAITING, CONNECTED, ERROR }

/** What the camera phone tells the main phone about its video (VideoLinkProtocol META message). */
data class RemoteCameraInfo(
    val width: Int,
    val height: Int,
    val rotationDeg: Int,
    val hfovDeg: Float,
)

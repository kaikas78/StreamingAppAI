package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Cylindrical panorama math for the two-phone rig.
 *
 * This is the Kotlin twin of `PANORAMA_FRAG` in OpenGlOverlayAdapter. Any change
 * here MUST be mirrored in the shader (and vice versa); the unit tests pin the
 * behaviour so the shader can be checked against them by eye.
 *
 * Coordinate conventions
 * - Panorama coordinates (pu, pv): 0..1, origin top-left. pu spans the whole
 *   horizontal angle `hfov + yawSeparation`; pv spans one camera's vertical FOV.
 * - World direction: x right, y up, z forward (tripod facing the centre of the court).
 * - Camera-local result [CameraUv.x]/[CameraUv.y]: −1..1, x right, y up, (0,0) =
 *   optical centre. [CameraUv.u]/[CameraUv.v]: GL texture coordinate before the
 *   SurfaceTexture matrix, origin bottom-left (same as the existing FULLSCREEN_QUAD).
 */
object PanoramaGeometry {

    data class CameraUv(val x: Float, val y: Float, val u: Float, val v: Float, val weight: Float)

    data class Sample(val main: CameraUv?, val remote: CameraUv?)

    fun rad(deg: Float): Float = (deg * PI / 180.0).toFloat()

    fun tanHalfHfov(p: PanoramaParams): Float = tan(rad(p.hfovDeg) / 2f)

    fun tanHalfVfov(p: PanoramaParams): Float = tanHalfHfov(p) / p.cameraAspect

    /** Total horizontal angle the panorama spans, in radians. */
    fun panoramaHfovRad(p: PanoramaParams): Float = rad(p.hfovDeg + p.yawSeparationDeg)

    /** Width/height of the panorama image (arc length vs. cylinder height at radius 1). */
    fun panoramaAspect(p: PanoramaParams): Float = panoramaHfovRad(p) / (2f * tanHalfVfov(p))

    fun mainYawDeg(p: PanoramaParams): Float =
        if (p.mainIsLeft) -p.yawSeparationDeg / 2f else p.yawSeparationDeg / 2f

    fun remoteYawDeg(p: PanoramaParams): Float = -mainYawDeg(p)

    /** World → main-camera rotation, row-major 3×3. */
    fun mainWorldToCamera(p: PanoramaParams): FloatArray = worldToCamera(mainYawDeg(p), 0f, 0f)

    /** World → remote-camera rotation, row-major 3×3. */
    fun remoteWorldToCamera(p: PanoramaParams): FloatArray =
        worldToCamera(remoteYawDeg(p), p.remotePitchDeg, p.remoteRollDeg)

    /**
     * Rotation taking a world direction into the frame of a camera that is turned
     * [yawDeg] to the right, [pitchDeg] up and rolled [rollDeg] counter-clockwise.
     * Camera-to-world is R = Ryaw · Rpitch · Rroll, so world-to-camera is Rᵀ.
     */
    fun worldToCamera(yawDeg: Float, pitchDeg: Float, rollDeg: Float): FloatArray {
        val cy = cos(rad(yawDeg)); val sy = sin(rad(yawDeg))
        val cp = cos(rad(pitchDeg)); val sp = sin(rad(pitchDeg))
        val cr = cos(rad(rollDeg)); val sr = sin(rad(rollDeg))
        // Row-major matrices.
        val ry = floatArrayOf(
            cy, 0f, sy,
            0f, 1f, 0f,
            -sy, 0f, cy,
        )
        val rp = floatArrayOf(
            1f, 0f, 0f,
            0f, cp, sp,
            0f, -sp, cp,
        )
        val rr = floatArrayOf(
            cr, -sr, 0f,
            sr, cr, 0f,
            0f, 0f, 1f,
        )
        return transpose(mul(mul(ry, rp), rr))
    }

    /** Unit-ish world direction for panorama point (pu, pv). */
    fun direction(pu: Float, pv: Float, p: PanoramaParams): FloatArray {
        val theta = (pu - 0.5f) * panoramaHfovRad(p)
        val y = (0.5f - pv) * 2f * tanHalfVfov(p)
        return floatArrayOf(sin(theta), y, cos(theta))
    }

    /** Projects a world direction into a camera; null when the camera can't see it. */
    fun cameraUv(worldToCam: FloatArray, d: FloatArray, p: PanoramaParams): CameraUv? {
        val c = apply(worldToCam, d)
        if (c[2] <= 1e-4f) return null
        val x = (c[0] / c[2]) / tanHalfHfov(p)
        val y = (c[1] / c[2]) / tanHalfVfov(p)
        if (abs(x) > 1f || abs(y) > 1f) return null
        val feather = p.featherFraction.coerceAtLeast(1e-3f)
        val weight = ((1f - abs(x)) / feather).coerceIn(0f, 1f)
        return CameraUv(x, y, (x + 1f) * 0.5f, (y + 1f) * 0.5f, weight)
    }

    fun sample(pu: Float, pv: Float, p: PanoramaParams): Sample {
        val d = direction(pu, pv, p)
        return Sample(
            main = cameraUv(mainWorldToCamera(p), d, p),
            remote = cameraUv(remoteWorldToCamera(p), d, p),
        )
    }

    /**
     * Blend weights (main, remote) for a panorama sample — the Kotlin twin of the shader's
     * seam logic. In the overlap each pixel comes from the camera it's more central in,
     * with a narrow cross-fade of width [PanoramaParams.featherFraction] around the seam.
     */
    fun seamWeights(s: Sample, p: PanoramaParams, remoteActive: Boolean = true): Pair<Float, Float> {
        val m = s.main
        val r = if (remoteActive) s.remote else null
        if (m != null && r != null) {
            val band = p.featherFraction.coerceAtLeast(1e-3f)
            val t = (0.5f + (abs(r.x) - abs(m.x)) / (2f * band)).coerceIn(0f, 1f)
            return t to (1f - t)
        }
        return (if (m != null) 1f else 0f) to (if (r != null) 1f else 0f)
    }

    /**
     * Vertical share of the panorama that is covered across its whole width. A
     * rectilinear camera's top/bottom edge dips towards the horizon at its sides (by
     * cos of the angle off-axis), so crops reaching beyond this showed black corners.
     */
    fun safeVerticalFraction(p: PanoramaParams): Float = cos(rad(p.hfovDeg) / 2f) * 0.97f

    /**
     * Horizontal panorama range (pu) the main camera covers on the horizon line.
     * Used to keep the virtual camera on the main half when the remote feed is lost.
     */
    /** World direction for camera-local point ([x], [y]) in −1..1 (x right, y up) of a camera with [camToWorld]. */
    fun cameraDirection(camToWorld: FloatArray, x: Float, y: Float, p: PanoramaParams): FloatArray =
        apply(camToWorld, floatArrayOf(x * tanHalfHfov(p), y * tanHalfVfov(p), 1f))

    /** Inverse of [direction]: panorama (pu, pv) for a world direction. */
    fun directionToPanorama(d: FloatArray, p: PanoramaParams): FloatArray {
        val theta = kotlin.math.atan2(d[0], d[2])
        val horiz = kotlin.math.sqrt(d[0] * d[0] + d[2] * d[2])
        val pu = theta / panoramaHfovRad(p) + 0.5f
        val pv = 0.5f - (d[1] / horiz) / (2f * tanHalfVfov(p))
        return floatArrayOf(pu, pv)
    }

    fun mainCoverage(p: PanoramaParams): ClosedFloatingPointRange<Float> {
        val total = p.hfovDeg + p.yawSeparationDeg
        val centre = mainYawDeg(p) / total + 0.5f
        val half = (p.hfovDeg / 2f) / total
        return (centre - half).coerceIn(0f, 1f)..(centre + half).coerceIn(0f, 1f)
    }

    /**
     * Builds a crop of [widthFraction] around ([centerX], [centerY]) whose on-screen
     * aspect equals [outputAspect], shrinking it if needed and keeping it fully
     * inside the panorama.
     */
    fun fitRect(
        centerX: Float,
        centerY: Float,
        widthFraction: Float,
        p: PanoramaParams,
        outputAspect: Float = 16f / 9f,
    ): VirtualCameraRect {
        val panoAspect = panoramaAspect(p)
        val safe = safeVerticalFraction(p)
        val vMin = 0.5f - safe / 2f
        val vMax = 0.5f + safe / 2f
        var wf = widthFraction.coerceIn(0.05f, 1f)
        var hf = wf * panoAspect / outputAspect
        if (hf > safe) {
            hf = safe
            wf = safe * outputAspect / panoAspect
        }
        val cx = centerX.coerceIn(wf / 2f, 1f - wf / 2f)
        val cy = centerY.coerceIn(vMin + hf / 2f, vMax - hf / 2f)
        return VirtualCameraRect(cx, cy, wf, hf)
    }

    /** Converts a row-major 3×3 to the column-major order glUniformMatrix3fv expects. */
    fun toColumnMajor(m: FloatArray): FloatArray = transpose(m)

    // ── tiny 3×3 helpers (row-major) ──────────────────────────────────────────

    internal fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(9)
        for (i in 0 until 3) for (j in 0 until 3) {
            var s = 0f
            for (k in 0 until 3) s += a[i * 3 + k] * b[k * 3 + j]
            r[i * 3 + j] = s
        }
        return r
    }

    internal fun transpose(m: FloatArray): FloatArray = floatArrayOf(
        m[0], m[3], m[6],
        m[1], m[4], m[7],
        m[2], m[5], m[8],
    )

    internal fun apply(m: FloatArray, v: FloatArray): FloatArray = floatArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )
}

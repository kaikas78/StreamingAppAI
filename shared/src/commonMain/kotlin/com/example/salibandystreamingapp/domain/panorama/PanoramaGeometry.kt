package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Cylindrical panorama math for the camera rig: two phones, an action camera with a
 * fisheye lens alone, or an action camera plus a phone.
 *
 * This is the Kotlin twin of `PANO_FRAG` in OpenGlOverlayAdapter. Any change
 * here MUST be mirrored in the shader (and vice versa); the unit tests pin the
 * behaviour so the shader can be checked against them by eye.
 *
 * Coordinate conventions
 * - Panorama coordinates (pu, pv): 0..1, origin top-left. pu spans the horizontal
 *   angle from [thetaMinRad] to thetaMin + [panoramaHfovRad] (the union of the enabled
 *   cameras); pv spans ±[tanHalfVfov] on the cylinder.
 * - World direction: x right, y up, z forward (tripod facing the centre of the court).
 * - Each camera sits at yaw ∓ yawSeparation/2 ("main" left when mainIsLeft) and has its
 *   own [Lens] (FOV + rectilinear/fisheye).
 * - Camera-local result [CameraUv.x]/[CameraUv.y]: −1..1, x right, y up, (0,0) =
 *   optical centre. [CameraUv.u]/[CameraUv.v]: GL texture coordinate before the
 *   SurfaceTexture matrix, origin bottom-left (same as the existing FULLSCREEN_QUAD).
 */
object PanoramaGeometry {

    data class CameraUv(val x: Float, val y: Float, val u: Float, val v: Float, val weight: Float)

    data class Sample(val main: CameraUv?, val remote: CameraUv?)

    /**
     * One camera's projection. [hfovDeg] is the angle across the frame width.
     * Rectilinear: x = tan(a)/tan(h/2). Fisheye (equidistant): r = a/(h/2).
     */
    data class Lens(val hfovDeg: Float, val type: LensType, val aspect: Float) {
        val halfRad: Float get() = rad(hfovDeg.coerceIn(10f, 200f)) / 2f
        val tanHalf: Float get() = tan(halfRad.coerceAtMost(rad(89f)))
        val isFisheye: Boolean get() = type == LensType.FISHEYE

        /** tan of the vertical half-angle at the image centre column. */
        val tanHalfV: Float
            get() = if (isFisheye) tan((halfRad / aspect).coerceAtMost(rad(80f))) else tanHalf / aspect

        /** Shader uniform: (fisheye?, tanHalf or halfRad, aspect, enabled). */
        fun uniform(enabled: Boolean): FloatArray = floatArrayOf(
            if (isFisheye) 1f else 0f, if (isFisheye) halfRad else tanHalf, aspect, if (enabled) 1f else 0f,
        )
    }

    /** A crop must stay inside this area so it never shows uncovered (black) corners. */
    data class SafeArea(val vFraction: Float, val uMin: Float, val uMax: Float)

    fun rad(deg: Float): Float = (deg * PI / 180.0).toFloat()

    fun mainLens(p: PanoramaParams) = Lens(p.hfovDeg, p.mainLens, p.cameraAspect)

    fun remoteLens(p: PanoramaParams) =
        Lens(if (p.remoteHfovDeg > 0f) p.remoteHfovDeg else p.hfovDeg, p.remoteLens, p.cameraAspect)

    /** Main slot enabled; when both are flagged off the main one is used. */
    private fun mainOn(p: PanoramaParams) = p.mainEnabled || !p.remoteEnabled

    /** tan of the main lens' horizontal half-FOV (rectilinear). Kept for callers that predate lenses. */
    fun tanHalfHfov(p: PanoramaParams): Float = mainLens(p).tanHalf

    /**
     * Vertical half-extent of the panorama as tan(elevation): the smallest of the enabled
     * cameras', so no camera leaves black bands above or below its part.
     */
    fun tanHalfVfov(p: PanoramaParams): Float {
        val m = if (mainOn(p)) mainLens(p).tanHalfV else Float.MAX_VALUE
        val r = if (p.remoteEnabled) remoteLens(p).tanHalfV else Float.MAX_VALUE
        return min(m, r)
    }

    fun mainYawDeg(p: PanoramaParams): Float =
        if (p.mainIsLeft) -p.yawSeparationDeg / 2f else p.yawSeparationDeg / 2f

    fun remoteYawDeg(p: PanoramaParams): Float = -mainYawDeg(p)

    private fun extent(yawDeg: Float, lens: Lens): Pair<Float, Float> {
        val h = lens.halfRad.coerceAtMost(rad(89f))
        return (rad(yawDeg) - h) to (rad(yawDeg) + h)
    }

    /** Left edge of the panorama, in radians of yaw. */
    fun thetaMinRad(p: PanoramaParams): Float {
        var lo = Float.MAX_VALUE
        if (mainOn(p)) lo = min(lo, extent(mainYawDeg(p), mainLens(p)).first)
        if (p.remoteEnabled) lo = min(lo, extent(remoteYawDeg(p), remoteLens(p)).first)
        return lo
    }

    /** Total horizontal angle the panorama spans, in radians. */
    fun panoramaHfovRad(p: PanoramaParams): Float {
        var hi = -Float.MAX_VALUE
        if (mainOn(p)) hi = max(hi, extent(mainYawDeg(p), mainLens(p)).second)
        if (p.remoteEnabled) hi = max(hi, extent(remoteYawDeg(p), remoteLens(p)).second)
        return hi - thetaMinRad(p)
    }

    /** Width/height of the panorama image (arc length vs. cylinder height at radius 1). */
    fun panoramaAspect(p: PanoramaParams): Float = panoramaHfovRad(p) / (2f * tanHalfVfov(p))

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
        val theta = thetaMinRad(p) + pu * panoramaHfovRad(p)
        val y = (0.5f - pv) * 2f * tanHalfVfov(p)
        return floatArrayOf(sin(theta), y, cos(theta))
    }

    /**
     * Camera-frame direction → camera-local (x, y) in −1..1 written to [out]; false when
     * the camera can't see it. Mirrors the shader's camUv().
     */
    fun projectInto(lens: Lens, cx: Float, cy: Float, cz: Float, out: FloatArray): Boolean {
        val x: Float
        val y: Float
        if (!lens.isFisheye) {
            if (cz <= 1e-4f) return false
            x = cx / cz / lens.tanHalf
            y = cy / cz / lens.tanHalf * lens.aspect
        } else {
            val len = sqrt(cx * cx + cy * cy + cz * cz)
            if (len < 1e-9f) return false
            val a = acos((cz / len).coerceIn(-1f, 1f))
            val rxy = sqrt(cx * cx + cy * cy)
            if (rxy < 1e-9f) {
                x = 0f; y = 0f
            } else {
                val r = a / lens.halfRad
                x = r * cx / rxy
                y = r * cy / rxy * lens.aspect
            }
        }
        if (abs(x) > 1f || abs(y) > 1f) return false
        out[0] = x; out[1] = y
        return true
    }

    /** Camera-local (x, y) in −1..1 → camera-frame direction written to [out] (inverse of [projectInto]). */
    fun rayInto(lens: Lens, x: Float, y: Float, out: FloatArray) {
        if (!lens.isFisheye) {
            out[0] = x * lens.tanHalf; out[1] = y * lens.tanHalf / lens.aspect; out[2] = 1f
        } else {
            val yy = y / lens.aspect
            val r = sqrt(x * x + yy * yy)
            if (r < 1e-9f) { out[0] = 0f; out[1] = 0f; out[2] = 1f; return }
            val a = r * lens.halfRad
            val s = sin(a)
            out[0] = s * x / r; out[1] = s * yy / r; out[2] = cos(a)
        }
    }

    /** Projects a world direction into a camera with [lens]; null when the camera can't see it. */
    fun cameraUv(worldToCam: FloatArray, d: FloatArray, p: PanoramaParams, lens: Lens = mainLens(p)): CameraUv? {
        val c = apply(worldToCam, d)
        val xy = FloatArray(2)
        if (!projectInto(lens, c[0], c[1], c[2], xy)) return null
        val x = xy[0]; val y = xy[1]
        val feather = p.featherFraction.coerceAtLeast(1e-3f)
        val weight = ((1f - abs(x)) / feather).coerceIn(0f, 1f)
        return CameraUv(x, y, (x + 1f) * 0.5f, (y + 1f) * 0.5f, weight)
    }

    fun sample(pu: Float, pv: Float, p: PanoramaParams): Sample {
        val d = direction(pu, pv, p)
        return Sample(
            main = if (mainOn(p)) cameraUv(mainWorldToCamera(p), d, p, mainLens(p)) else null,
            remote = if (p.remoteEnabled) cameraUv(remoteWorldToCamera(p), d, p, remoteLens(p)) else null,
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

    // ── safe crop area ────────────────────────────────────────────────────────

    // Benign race: a reference write is atomic and a stale value is just recomputed.
    private var safeCache: Pair<PanoramaParams, SafeArea>? = null

    /**
     * Where a crop may go without showing uncovered (black) corners.
     *
     * Two phones with the same lens: the whole width, and a height of cos(hfov/2)·0.97 —
     * a rectilinear camera's top/bottom edge dips towards the horizon at its sides.
     * Fisheye or mixed lenses: measured numerically. For each panorama column the
     * vertically covered share is found; then the height/width pair that allows the
     * widest 16:9 crop (plus some room to pan) is chosen. A fisheye covers almost
     * nothing at the very ends of the horizon, so the usable width ends a bit inside them.
     */
    fun safeArea(p: PanoramaParams): SafeArea {
        safeCache?.let { (k, v) -> if (k == p) return v }
        val v = computeSafeArea(p)
        safeCache = p to v
        return v
    }

    private fun computeSafeArea(p: PanoramaParams): SafeArea {
        val m = mainLens(p); val r = remoteLens(p)
        val lenses = buildList { if (mainOn(p)) add(m); if (p.remoteEnabled) add(r) }
        if (lenses.all { !it.isFisheye } && lenses.all { abs(it.hfovDeg - lenses[0].hfovDeg) < 1e-3f }) {
            return SafeArea(cos(lenses[0].halfRad) * 0.97f, 0f, 1f)
        }
        val cols = 120
        val steps = 48
        val cov = FloatArray(cols)
        for (i in 0 until cols) {
            val pu = (i + 0.5f) / cols
            var k = 0
            while (k < steps) {
                val dv = 0.5f * (k + 1) / steps
                val up = sample(pu, 0.5f - dv, p); val dn = sample(pu, 0.5f + dv, p)
                if ((up.main == null && up.remote == null) || (dn.main == null && dn.remote == null)) break
                k++
            }
            cov[i] = k.toFloat() / steps   // covered share of the height, centred
        }
        val k169 = (16f / 9f) / panoramaAspect(p)   // crop width per unit of crop height
        var best = SafeArea(0.3f, 0f, 1f)
        var bestScore = -1f
        var s = 1f
        while (s >= 0.3f - 1e-4f) {
            // Longest run of columns covered at least s.
            var runStart = -1; var bestLen = 0; var bestStart = 0
            for (i in 0..cols) {
                val ok = i < cols && cov[i] >= s
                if (ok && runStart < 0) runStart = i
                if (!ok && runStart >= 0) {
                    if (i - runStart > bestLen) { bestLen = i - runStart; bestStart = runStart }
                    runStart = -1
                }
            }
            val width = bestLen.toFloat() / cols
            val score = min(width, s * k169) + 0.25f * width
            if (width > 0f && score > bestScore + 1e-5f) {
                bestScore = score
                // One column / step of margin for the discrete sampling.
                best = SafeArea(
                    (s - 1f / steps).coerceAtLeast(0.05f),
                    (bestStart + 1f) / cols,
                    (bestStart + bestLen - 1f) / cols,
                )
            }
            s -= 0.02f
        }
        return best
    }

    /** Vertical share of the panorama a crop may use (see [safeArea]). */
    fun safeVerticalFraction(p: PanoramaParams): Float = safeArea(p).vFraction

    /** World direction for camera-local point ([x], [y]) in −1..1 of a camera with [camToWorld]. */
    fun cameraDirection(
        camToWorld: FloatArray, x: Float, y: Float, p: PanoramaParams, lens: Lens = mainLens(p),
    ): FloatArray {
        val v = FloatArray(3)
        rayInto(lens, x, y, v)
        return apply(camToWorld, v)
    }

    /** Inverse of [direction]: panorama (pu, pv) for a world direction. */
    fun directionToPanorama(d: FloatArray, p: PanoramaParams): FloatArray {
        val theta = atan2(d[0], d[2])
        val horiz = sqrt(d[0] * d[0] + d[2] * d[2])
        val pu = (theta - thetaMinRad(p)) / panoramaHfovRad(p)
        val pv = 0.5f - (d[1] / horiz) / (2f * tanHalfVfov(p))
        return floatArrayOf(pu, pv)
    }

    private fun coverage(yawDeg: Float, lens: Lens, p: PanoramaParams): ClosedFloatingPointRange<Float> {
        val (lo, hi) = extent(yawDeg, lens)
        val t0 = thetaMinRad(p); val span = panoramaHfovRad(p)
        return ((lo - t0) / span).coerceIn(0f, 1f)..((hi - t0) / span).coerceIn(0f, 1f)
    }

    /**
     * Horizontal panorama range (pu) the main camera covers on the horizon line.
     * Used to keep the virtual camera on the main half when the remote feed is lost.
     */
    fun mainCoverage(p: PanoramaParams): ClosedFloatingPointRange<Float> =
        coverage(mainYawDeg(p), mainLens(p), p)

    /** Horizontal range the virtual camera may use when the remote feed is not (yet) live. */
    fun coverageWithoutRemote(p: PanoramaParams): ClosedFloatingPointRange<Float> =
        if (p.mainEnabled) mainCoverage(p) else 0f..1f

    /**
     * Builds a crop of [widthFraction] around ([centerX], [centerY]) whose on-screen
     * aspect equals [outputAspect], shrinking it if needed and keeping it fully
     * inside the covered panorama ([safeArea]).
     */
    fun fitRect(
        centerX: Float,
        centerY: Float,
        widthFraction: Float,
        p: PanoramaParams,
        outputAspect: Float = 16f / 9f,
    ): VirtualCameraRect {
        val panoAspect = panoramaAspect(p)
        val area = safeArea(p)
        val safe = area.vFraction
        val vMin = 0.5f - safe / 2f
        val vMax = 0.5f + safe / 2f
        val maxW = (area.uMax - area.uMin).coerceAtLeast(0.05f)
        var wf = widthFraction.coerceIn(0.05f, maxW)
        var hf = wf * panoAspect / outputAspect
        if (hf > safe) {
            hf = safe
            wf = safe * outputAspect / panoAspect
        }
        val cx = centerX.coerceIn(area.uMin + wf / 2f, area.uMax - wf / 2f)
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

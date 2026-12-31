package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where the camera stands. SIDE_CENTRE is the default and needs no calibration. */
enum class CameraPlacement { SIDE_CENTRE, SIDE_OFFSET, CORNER, BEHIND_GOAL }

/**
 * Court floor ↔ camera mapping from the four court corners tapped by the operator.
 *
 * All cameras of the rig share one optical centre, so the floor plane and the viewing
 * directions are related by a projective map (homography): d ∝ H · (X, Y, 1), where
 * (X, Y) are metres on the court (X along the court 0..[lengthM] from the first tapped
 * end, Y across 0..[widthM]) and d is a world direction ([PanoramaGeometry.direction]).
 * Storing directions (not panorama coordinates) keeps the calibration valid when the
 * seam calibration changes.
 *
 * With it, the AI works in court coordinates whatever the camera position — side,
 * corner or behind a goal — and the framing is projected back into the picture (far
 * play → tight crop, near play → wide crop).
 */
class CourtCalibration private constructor(
    /** World directions of the tapped points, in court order (0,0), (0,W), (X2,W), (X2,0). */
    val corners: List<FloatArray>,
    val lengthM: Float,
    val widthM: Float,
    /**
     * True when the second pair of points is the centre line's ends (X2 = L/2) instead of
     * the other end's corners (X2 = L). Behind a goal the near corners are usually out of
     * the picture, so the far end + centre line are tapped.
     */
    val secondPairAtCentre: Boolean,
    private val h: FloatArray,      // court (X, Y, 1) → direction, row-major 3×3
    private val hInv: FloatArray,
) {
    /** World direction of court point ([x], [y]) in metres. */
    fun courtToDirection(x: Float, y: Float): FloatArray = mulV(h, floatArrayOf(x, y, 1f))

    /** Court point (metres) seen in direction [d], or null when [d] doesn't hit the floor in front. */
    fun directionToCourt(d: FloatArray): FloatArray? {
        val q = mulV(hInv, d)
        if (q[2] <= 1e-6f) return null
        return floatArrayOf(q[0] / q[2], q[1] / q[2])
    }

    /** Panorama (pu, pv) of a court point given as fractions ([u] along, [v] across). */
    fun courtToPanorama(u: Float, v: Float, p: PanoramaParams): FloatArray =
        PanoramaGeometry.directionToPanorama(courtToDirection(u * lengthM, v * widthM), p)

    /** Court fractions (u along, v across) of panorama point (pu, pv), or null if above the floor's horizon. */
    fun panoramaToCourt(pu: Float, pv: Float, p: PanoramaParams): FloatArray? {
        val c = directionToCourt(PanoramaGeometry.direction(pu, pv, p)) ?: return null
        return floatArrayOf(c[0] / lengthM, c[1] / widthM)
    }

    fun serialize(): String =
        corners.joinToString(";") { "${it[0]},${it[1]},${it[2]}" } + "|$lengthM|$widthM|$secondPairAtCentre"

    companion object {
        const val DEFAULT_LENGTH_M = 40f
        const val DEFAULT_WIDTH_M = 20f

        /**
         * From four tapped panorama points: first the two corners of one end (along its
         * end board), then the two corners of the other end — or, with [secondPairAtCentre],
         * the two ends of the centre line. If the second pair was tapped in the opposite
         * direction the outline would cross itself; that is detected and fixed. Null when
         * the points are degenerate (three in a line).
         */
        fun fromPanoramaPoints(
            points: List<Pair<Float, Float>>, p: PanoramaParams, secondPairAtCentre: Boolean = false,
            lengthM: Float = DEFAULT_LENGTH_M, widthM: Float = DEFAULT_WIDTH_M,
        ): CourtCalibration? {
            if (points.size != 4) return null
            var pts = points
            if (segmentsCross(pts[1], pts[2], pts[3], pts[0])) pts = listOf(pts[0], pts[1], pts[3], pts[2])
            val dirs = pts.map { (u, v) -> PanoramaGeometry.direction(u, v, p) }
            return fromDirections(dirs, lengthM, widthM, secondPairAtCentre)
        }

        fun fromDirections(
            dirs: List<FloatArray>, lengthM: Float, widthM: Float, secondPairAtCentre: Boolean = false,
        ): CourtCalibration? {
            if (dirs.size != 4) return null
            val x2 = if (secondPairAtCentre) lengthM / 2f else lengthM
            val court = listOf(
                floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, widthM, 1f),
                floatArrayOf(x2, widthM, 1f), floatArrayOf(x2, 0f, 1f),
            )
            val bd = basis(dirs) ?: return null
            val bc = basis(court) ?: return null
            val bcInv = inverse(bc) ?: return null
            var h = mul(bd, bcInv)
            // d ∝ ±H·p — pick the sign that maps the court in front of the camera.
            val centre = mulV(h, floatArrayOf(x2 / 2f, widthM / 2f, 1f))
            val avg = FloatArray(3) { i -> dirs.sumOf { it[i].toDouble() }.toFloat() }
            if (centre[0] * avg[0] + centre[1] * avg[1] + centre[2] * avg[2] < 0f) h = FloatArray(9) { -h[it] }
            val hInv = inverse(h) ?: return null
            val cal = CourtCalibration(dirs.map { it.copyOf() }, lengthM, widthM, secondPairAtCentre, h, hInv)
            // All four corners must land on the floor in front.
            if (court.any { cal.directionToCourt(cal.courtToDirection(it[0], it[1])) == null }) return null
            return cal
        }

        fun parse(s: String?): CourtCalibration? = runCatching {
            if (s.isNullOrBlank()) return null
            val parts = s.split("|")
            val dirs = parts[0].split(";").map { c -> c.split(",").map { it.toFloat() }.toFloatArray() }
            fromDirections(
                dirs, parts.getOrNull(1)?.toFloat() ?: DEFAULT_LENGTH_M, parts.getOrNull(2)?.toFloat() ?: DEFAULT_WIDTH_M,
                parts.getOrNull(3)?.toBoolean() ?: false,
            )
        }.getOrNull()

        private fun segmentsCross(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>, d: Pair<Float, Float>): Boolean {
            fun orient(p: Pair<Float, Float>, q: Pair<Float, Float>, r: Pair<Float, Float>) =
                (q.first - p.first) * (r.second - p.second) - (q.second - p.second) * (r.first - p.first)
            val o1 = orient(a, b, c); val o2 = orient(a, b, d)
            val o3 = orient(c, d, a); val o4 = orient(c, d, b)
            return o1 * o2 < 0f && o3 * o4 < 0f
        }

        /** Projective basis: [p1 p2 p3]·diag(λ) with λ solving [p1 p2 p3]·λ = p4. */
        private fun basis(p: List<FloatArray>): FloatArray? {
            val m = floatArrayOf(
                p[0][0], p[1][0], p[2][0],
                p[0][1], p[1][1], p[2][1],
                p[0][2], p[1][2], p[2][2],
            )
            val inv = inverse(m) ?: return null
            val l = mulV(inv, p[3])
            if (l.any { abs(it) < 1e-6f }) return null
            return floatArrayOf(
                m[0] * l[0], m[1] * l[1], m[2] * l[2],
                m[3] * l[0], m[4] * l[1], m[5] * l[2],
                m[6] * l[0], m[7] * l[1], m[8] * l[2],
            )
        }

        internal fun inverse(m: FloatArray): FloatArray? {
            val a = m.map { it.toDouble() }
            val det = a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6])
            if (abs(det) < 1e-12) return null
            val r = doubleArrayOf(
                a[4] * a[8] - a[5] * a[7], a[2] * a[7] - a[1] * a[8], a[1] * a[5] - a[2] * a[4],
                a[5] * a[6] - a[3] * a[8], a[0] * a[8] - a[2] * a[6], a[2] * a[3] - a[0] * a[5],
                a[3] * a[7] - a[4] * a[6], a[1] * a[6] - a[0] * a[7], a[0] * a[4] - a[1] * a[3],
            )
            return FloatArray(9) { (r[it] / det).toFloat() }
        }

        private fun mul(a: FloatArray, b: FloatArray): FloatArray = FloatArray(9) { k ->
            val i = k / 3; val j = k % 3
            a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
        }

        internal fun mulV(m: FloatArray, v: FloatArray): FloatArray = floatArrayOf(
            m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
            m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
            m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
        )
    }
}

/**
 * Court-space AI for cameras not on the side line: detections go into court
 * coordinates, the AI ([ActionFocusEstimator], [PlayDirectionTracker]) decides there,
 * and its target is turned back into a panorama crop.
 *
 * In the court frame x = along the court (0..1, end to end) and y = across (0..1), so the
 * existing AI — written for a side view where the court runs left to right — applies
 * unchanged, with exact court ends ([COURT]).
 */
object CourtFraming {

    /** The court in the court frame: exactly 0..1. */
    val COURT = CourtExtents(0f, 1f)

    /** Estimator settings for the court frame (no "court band" filter — that's done here). */
    fun estimatorConfig(base: ActionFocusEstimator.Config): ActionFocusEstimator.Config =
        base.copy(courtTop = -0.2f, courtBottom = 1.2f, maxWidth = 1f)

    /**
     * Detections in court coordinates. Players are placed by their feet, the ball by its
     * centre; anything clearly off the court (benches, spectators) is dropped.
     */
    fun toCourtFrame(dets: List<Detection>, cal: CourtCalibration, p: PanoramaParams): List<Detection> =
        dets.mapNotNull { d ->
            val footY = if (d.kind == DetectionKind.BALL) d.centerY else d.centerY + d.height / 2f
            val c = cal.panoramaToCourt(d.centerX, footY, p) ?: return@mapNotNull null
            if (c[0] < -0.04f || c[0] > 1.04f || c[1] < -0.08f || c[1] > 1.08f) return@mapNotNull null
            d.copy(centerX = c[0], centerY = c[1], width = 0.01f, height = 0f)
        }

    /**
     * Panorama crop (centre x, centre y, width fraction) that shows the court strip
     * [uCentre] ± [uWidth]/2 (fractions of the court length) across the full court width,
     * plus standing players at its far side.
     */
    fun frameStrip(
        cal: CourtCalibration, p: PanoramaParams, uCentre: Float, uWidth: Float, outputAspect: Float = 16f / 9f,
    ): FloatArray {
        val u0 = (uCentre - uWidth / 2f).coerceIn(-0.03f, 1.03f)
        val u1 = (uCentre + uWidth / 2f).coerceIn(-0.03f, 1.03f)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        val panoAspect = PanoramaGeometry.panoramaAspect(p)
        for (i in 0..4) for (j in 0..4) {
            val u = u0 + (u1 - u0) * i / 4f
            val v = -0.03f + 1.06f * j / 4f
            val q = cal.courtToPanorama(u, v, p)
            // A standing player (≈ 1.8 m) at this spot: as tall as 0.9 × the picture
            // distance of 2 m of floor across the court here.
            val q2 = cal.courtToPanorama(u, v + 2f / cal.widthM, p)
            val personH = 0.9f * sqrt(sq((q2[0] - q[0]) * panoAspect) + sq(q2[1] - q[1]))
            minX = min(minX, q[0]); maxX = max(maxX, q[0])
            minY = min(minY, q[1] - personH); maxY = max(maxY, q[1])
        }
        val bw = maxX - minX
        val bh = maxY - minY
        val w = max(bw, bh * outputAspect / panoAspect) * 1.06f
        return floatArrayOf((minX + maxX) / 2f, (minY + maxY) / 2f, w)
    }

    /** The AI's court-frame target as a panorama target for the virtual camera. */
    fun toPanoramaTarget(t: FocusTarget, cal: CourtCalibration, p: PanoramaParams): FocusTarget {
        val f = frameStrip(cal, p, t.x, t.widthFraction)
        return FocusTarget(f[0].coerceIn(0f, 1f), f[1].coerceIn(0f, 1f), f[2].coerceIn(0.05f, 1f), t.source)
    }

    /**
     * Court lines as panorama polylines for drawing on the mini-map: outline, centre line
     * and the two goal lines (3.5 m in from the ends).
     */
    fun outline(cal: CourtCalibration, p: PanoramaParams): List<List<FloatArray>> {
        fun line(u0: Float, v0: Float, u1: Float, v1: Float) =
            (0..16).map { k -> cal.courtToPanorama(u0 + (u1 - u0) * k / 16f, v0 + (v1 - v0) * k / 16f, p) }
        val g = 3.5f / cal.lengthM
        return listOf(
            line(0f, 0f, 0f, 1f), line(0f, 1f, 1f, 1f), line(1f, 1f, 1f, 0f), line(1f, 0f, 0f, 0f),
            line(0.5f, 0f, 0.5f, 1f), line(g, 0.3f, g, 0.7f), line(1f - g, 0.3f, 1f - g, 0.7f),
        )
    }

    private fun sq(x: Float) = x * x
}

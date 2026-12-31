package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.sqrt

/** Small greyscale image (0..1), row 0 = top. Used for seam auto-alignment. */
class GrayImage(val width: Int, val height: Int, val px: FloatArray) {

    /** Bilinear sample at pixel coordinates (centre of the top-left pixel = 0,0), clamped to the edges. */
    fun sample(col: Float, row: Float): Float {
        val c = col.coerceIn(0f, width - 1.001f)
        val r = row.coerceIn(0f, height - 1.001f)
        val c0 = c.toInt(); val r0 = r.toInt()
        val fc = c - c0; val fr = r - r0
        val i = r0 * width + c0
        return px[i] * (1 - fc) * (1 - fr) + px[i + 1] * fc * (1 - fr) +
            px[i + width] * (1 - fc) * fr + px[i + width + 1] * fc * fr
    }

    /** Half-size image (2×2 box average). */
    fun downscale2(): GrayImage {
        val w = width / 2; val h = height / 2
        val out = FloatArray(w * h)
        for (r in 0 until h) for (c in 0 until w) {
            val i = 2 * r * width + 2 * c
            out[r * w + c] = (px[i] + px[i + 1] + px[i + width] + px[i + width + 1]) * 0.25f
        }
        return GrayImage(w, h, out)
    }

    /**
     * Edge-strength image: |∂x| + |∂y| (central differences), then two 3×3 box blurs
     * so the alignment search has a smooth, wide basin. Comparing edges rather than
     * raw brightness makes the match insensitive to the two phones' exposure difference.
     */
    fun gradient(): GrayImage {
        var g = FloatArray(width * height)
        for (r in 1 until height - 1) for (c in 1 until width - 1) {
            val i = r * width + c
            g[i] = abs(px[i + 1] - px[i - 1]) + abs(px[i + width] - px[i - width])
        }
        repeat(2) {
            val h = g.copyOf()
            for (r in 1 until height - 1) for (c in 1 until width - 1) {
                val i = r * width + c
                g[i] = (h[i - width - 1] + h[i - width] + h[i - width + 1] +
                    h[i - 1] + h[i] + h[i + 1] +
                    h[i + width - 1] + h[i + width] + h[i + width + 1]) / 9f
            }
        }
        return GrayImage(width, height, g)
    }

    companion object {
        fun fromRgba(frame: AnalysisFrame): GrayImage {
            val n = frame.width * frame.height
            val out = FloatArray(n)
            val b = frame.rgba
            for (i in 0 until n) {
                val o = i * 4
                out[i] = ((b[o].toInt() and 0xFF) * 0.299f + (b[o + 1].toInt() and 0xFF) * 0.587f +
                    (b[o + 2].toInt() and 0xFF) * 0.114f) / 255f
            }
            return GrayImage(frame.width, frame.height, out)
        }
    }
}

/**
 * Seam auto-alignment for the two-phone rig.
 *
 * Both phones see the same strip of court around the centre line: the main camera's
 * inner edge and the remote camera's inner edge. For a candidate calibration, points
 * on the main camera's inner side are projected into the remote camera with the same
 * model the stitching shader uses ([PanoramaGeometry]). The edge images are then
 * compared with normalised cross-correlation (NCC). The search maximises that match:
 *  1. for both "this phone films left/right" options, a coarse grid over the angle
 *     between the phones (±30° around the current value, 1° steps), the other phone's
 *     tilt (±8°, 2° steps) and roll (±15°, 3° steps), at quarter resolution;
 *  2. coordinate-descent refinement of angle, tilt and roll from the 6 best starts,
 *     at quarter, half and then full resolution.
 *
 * The roll grid matters: in a real game (2026-12-19) the other phone was rolled about
 * 10°. The first version only tried tilt values and never reached it; it accepted
 * a wrong fit, which showed up as double images along the seam.
 *
 * Works for any lens pair (two phones, fisheye action camera + phone): points are
 * mapped with [PanoramaGeometry.rayInto] / [PanoramaGeometry.projectInto].
 *
 * The field of view is NOT fitted. From a narrow overlap it can't be separated from
 * the angle between the phones (a wrong FOV is compensated by the angle and the seam
 * still lines up), so it stays at the camera-metadata or slider value. Finally the
 * remote camera's brightness gain is measured on the matched points.
 *
 * Verified on synthetic views (unit tests) and, in a prototype of the same algorithm,
 * on views rendered from real O2U18 hall footage with the other phone rolled 5–12°
 * and tilted 2–6°: exact angle, tilt and roll every time (match 98–99 %).
 */
object SeamCalibrator {

    data class Result(
        val params: PanoramaParams,
        /** NCC of the edge images over the overlap, −1..1. ≥ [MIN_SCORE] counts as success. */
        val score: Float,
        val samples: Int,
        val success: Boolean,
    )

    /** Below this the fit is rejected and the old calibration kept (a 0.57 fit was visibly wrong). */
    const val MIN_SCORE = 0.6f
    const val MIN_SAMPLES = 150

    private const val GRID_X = 48
    private const val GRID_Y = 28
    private const val SEARCH_RANGE_DEG = 30f

    private enum class Knob { SEP, PITCH, ROLL }

    fun calibrate(main: GrayImage, remote: GrayImage, start: PanoramaParams, tryBothSides: Boolean = true): Result {
        val main2 = main.downscale2(); val remote2 = remote.downscale2()
        val mg = main.gradient(); val rg = remote.gradient()
        val mg2 = main2.gradient(); val rg2 = remote2.gradient()
        val mg4 = main2.downscale2().gradient(); val rg4 = remote2.downscale2().gradient()

        var bestParams: PanoramaParams? = null
        var bestScore = -2f
        val sides = if (tryBothSides) listOf(start.mainIsLeft, !start.mainIsLeft) else listOf(start.mainIsLeft)
        for (left in sides) {
            val base = start.copy(mainIsLeft = left, remotePitchDeg = 0f, remoteRollDeg = 0f)
            val candidates = ArrayList<Pair<Float, PanoramaParams>>()
            var sep = (start.yawSeparationDeg - SEARCH_RANGE_DEG).coerceAtLeast(0f)
            val sepEnd = (start.yawSeparationDeg + SEARCH_RANGE_DEG).coerceAtMost(150f)
            while (sep <= sepEnd + 1e-3f) {
                var pitch = -8f
                while (pitch <= 8f + 1e-3f) {
                    var roll = -15f
                    while (roll <= 15f + 1e-3f) {
                        val q = base.copy(yawSeparationDeg = sep, remotePitchDeg = pitch, remoteRollDeg = roll)
                        candidates += score(q, mg4, rg4).first to q
                        roll += 3f
                    }
                    pitch += 2f
                }
                sep += 1f
            }
            candidates.sortByDescending { it.first }
            for ((_, q0) in candidates.take(6)) {
                val q1 = refine(q0, mg4, rg4, floatArrayOf(2f, 1f))
                val q2 = refine(q1, mg2, rg2, floatArrayOf(1f, 0.5f))
                val q3 = refine(q2, mg, rg, floatArrayOf(0.5f, 0.25f, 0.1f))
                val s = score(q3, mg, rg).first
                if (s > bestScore) { bestScore = s; bestParams = q3 }
            }
        }

        val p = bestParams ?: return Result(start, -1f, 0, false)
        val (s, n) = score(p, mg, rg)
        if (s < MIN_SCORE || n < MIN_SAMPLES) return Result(start, s, n, false)
        val gain = measureGain(p, main, remote)
        return Result(p.copy(remoteGain = gain), s, n, true)
    }

    // ── internals ───────────────────────────────────────────────────────────

    private fun refine(start: PanoramaParams, mg: GrayImage, rg: GrayImage, steps: FloatArray): PanoramaParams {
        var p = start
        var best = score(p, mg, rg).first
        for (step in steps) {
            var improved = true
            while (improved) {
                improved = false
                for (k in Knob.values()) for (sign in intArrayOf(1, -1)) {
                    val q = nudge(p, k, sign * step) ?: continue
                    val s = score(q, mg, rg).first
                    if (s > best + 1e-5f) { best = s; p = q; improved = true }
                }
            }
        }
        return p
    }

    private fun nudge(p: PanoramaParams, k: Knob, d: Float): PanoramaParams? = when (k) {
        Knob.SEP -> (p.yawSeparationDeg + d).takeIf { it in 0f..150f }?.let { p.copy(yawSeparationDeg = it) }
        Knob.PITCH -> (p.remotePitchDeg + d).takeIf { it in -15f..15f }?.let { p.copy(remotePitchDeg = it) }
        Knob.ROLL -> (p.remoteRollDeg + d).takeIf { it in -20f..20f }?.let { p.copy(remoteRollDeg = it) }
    }

    /** Calls [visit] with (main col, main row, remote col, remote row) for each overlap sample. */
    private inline fun forEachMatch(
        p: PanoramaParams, mw: Int, mh: Int, rw: Int, rh: Int,
        visit: (Float, Float, Float, Float) -> Unit,
    ) {
        val m = PanoramaGeometry.transpose(PanoramaGeometry.mainWorldToCamera(p))
        val r = PanoramaGeometry.remoteWorldToCamera(p)
        val ml = PanoramaGeometry.mainLens(p)
        val rl = PanoramaGeometry.remoteLens(p)
        val v = FloatArray(3)
        val xy = FloatArray(2)
        for (gy in 0 until GRID_Y) {
            val y = -0.9f + 1.8f * gy / (GRID_Y - 1)
            for (gx in 0 until GRID_X) {
                // Main camera's inner side: its right part when it films the left half.
                val xr = -0.4f + 1.37f * gx / (GRID_X - 1)
                val x = if (p.mainIsLeft) xr else -xr
                PanoramaGeometry.rayInto(ml, x, y, v)
                val dx = m[0] * v[0] + m[1] * v[1] + m[2] * v[2]
                val dy = m[3] * v[0] + m[4] * v[1] + m[5] * v[2]
                val dz = m[6] * v[0] + m[7] * v[1] + m[8] * v[2]
                val cx = r[0] * dx + r[1] * dy + r[2] * dz
                val cy = r[3] * dx + r[4] * dy + r[5] * dz
                val cz = r[6] * dx + r[7] * dy + r[8] * dz
                if (!PanoramaGeometry.projectInto(rl, cx, cy, cz, xy)) continue
                val rx = xy[0]; val ry = xy[1]
                if (abs(rx) >= 0.98f || abs(ry) >= 0.98f) continue
                visit(
                    (x + 1f) / 2f * mw - 0.5f, (1f - y) / 2f * mh - 0.5f,
                    (rx + 1f) / 2f * rw - 0.5f, (1f - ry) / 2f * rh - 0.5f,
                )
            }
        }
    }

    /** (NCC, sample count) of the edge images over the overlap for calibration [p]. */
    internal fun score(p: PanoramaParams, mg: GrayImage, rg: GrayImage): Pair<Float, Int> {
        var n = 0
        var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
        forEachMatch(p, mg.width, mg.height, rg.width, rg.height) { mc, mr, rc, rr ->
            val a = mg.sample(mc, mr).toDouble()
            val b = rg.sample(rc, rr).toDouble()
            n++; sa += a; sb += b; saa += a * a; sbb += b * b; sab += a * b
        }
        if (n < MIN_SAMPLES) return -1f to n
        val cov = sab - sa * sb / n
        val va = saa - sa * sa / n
        val vb = sbb - sb * sb / n
        val den = sqrt(va * vb)
        return (if (den > 1e-12) (cov / den).toFloat() else -1f) to n
    }

    /** Remote brightness multiplier that makes the overlap match the main camera. */
    private fun measureGain(p: PanoramaParams, main: GrayImage, remote: GrayImage): Float {
        var sm = 0.0; var sr = 0.0
        forEachMatch(p, main.width, main.height, remote.width, remote.height) { mc, mr, rc, rr ->
            sm += main.sample(mc, mr); sr += remote.sample(rc, rr)
        }
        if (sr <= 1e-6) return 1f
        return (sm / sr).toFloat().coerceIn(0.5f, 2f)
    }
}

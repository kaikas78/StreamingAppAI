package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Automatic rink detection on synthetic halls rendered through the real panorama geometry. */
class CourtDetectorTest {

    private val fish = PanoramaParams(hfovDeg = 150f, mainLens = LensType.FISHEYE, remoteEnabled = false)

    private val courtBlue = intArrayOf(60, 90, 170)
    private val hallBrown = intArrayOf(150, 120, 90)

    /** Camera at [cam] (X along the court, Y across, Z up), heading [yawDeg], tilted [pitchDeg] down. */
    private inner class Hall(
        val cam: FloatArray, yawDeg: Float, pitchDeg: Float,
        val outside: IntArray, val players: Int = 10, val radius: Float = 2f,
        val board: IntArray = intArrayOf(235, 235, 235),
        /** Boards covered with 2 m sponsor panels of mixed colours (incl. the court's blue-ish). */
        val ads: Boolean = false,
        val centreLine: Boolean = false,
        /** Hall floor extent (x0, y0, x1, y1); beyond it the walls. */
        val hall: FloatArray? = null,
    ) {
        private val yaw = PanoramaGeometry.rad(yawDeg)
        private val pt = PanoramaGeometry.rad(-pitchDeg)
        val f = floatArrayOf(cos(yaw) * cos(pt), sin(yaw) * cos(pt), sin(pt))
        val r = floatArrayOf(sin(yaw), -cos(yaw), 0f)
        val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
        private val rnd = Random(7)
        private val people = List(players) { floatArrayOf(2f + 36f * rnd.nextFloat(), 1f + 18f * rnd.nextFloat()) }

        /** Panorama direction (main camera frame after the slot's yaw) → world direction. */
        fun world(d: FloatArray): FloatArray {
            val c = PanoramaGeometry.apply(PanoramaGeometry.mainWorldToCamera(fish), d)
            return FloatArray(3) { c[0] * r[it] + c[1] * u[it] + c[2] * f[it] }
        }

        /** Panorama (pu, pv) of a court point (metres, height z). */
        fun pano(x: Float, y: Float, z: Float = 0f): FloatArray {
            val v = floatArrayOf(x - cam[0], y - cam[1], z - cam[2])
            val c = floatArrayOf(dot(v, r), dot(v, u), dot(v, f))
            val m = PanoramaGeometry.transpose(PanoramaGeometry.mainWorldToCamera(fish))
            return PanoramaGeometry.directionToPanorama(PanoramaGeometry.apply(m, c), fish)
        }

        fun colour(pu: Float, pv: Float): IntArray {
            if (PanoramaGeometry.sample(pu, pv, fish).main == null) return intArrayOf(0, 0, 0)
            val wd = world(PanoramaGeometry.direction(pu, pv, fish))
            val tf = if (wd[2] < -1e-6f) -cam[2] / wd[2] else Float.MAX_VALUE
            // Players: dark/red posts 0.3 m wide, 1.8 m tall.
            for ((k, pl) in people.withIndex()) {
                val wh2 = wd[0] * wd[0] + wd[1] * wd[1]
                val t = ((pl[0] - cam[0]) * wd[0] + (pl[1] - cam[1]) * wd[1]) / wh2
                val ex = cam[0] + wd[0] * t - pl[0]; val ey = cam[1] + wd[1] * t - pl[1]; val z = cam[2] + wd[2] * t
                if (t > 0 && t < tf && hypot(ex, ey) < 0.3f && z in 0f..1.8f) {
                    return if (k % 2 == 0) intArrayOf(30, 30, 40) else intArrayOf(220, 40, 40)
                }
            }
            // Boards: 0.5 m high along the rectangle, hit before the floor.
            var tb = Float.MAX_VALUE
            var boardPos = 0f
            for ((axis, value) in listOf(0 to 0f, 0 to 40f, 1 to 0f, 1 to 20f)) {
                if (abs(wd[axis]) < 1e-9f) continue
                val t = (value - cam[axis]) / wd[axis]
                val other = 1 - axis
                val q = cam[other] + wd[other] * t; val z = cam[2] + wd[2] * t
                val hi = if (axis == 0) 20f else 40f
                if (t > 0 && q in 0f..hi && z in 0f..0.5f && t < tb) { tb = t; boardPos = q + value * 7f }
            }
            if (tb < tf) {
                if (!ads) return board
                val palette = listOf(
                    intArrayOf(230, 230, 230), intArrayOf(200, 30, 30), intArrayOf(20, 60, 160), intArrayOf(250, 200, 0),
                    intArrayOf(20, 20, 20), intArrayOf(0, 140, 70), intArrayOf(240, 240, 240),
                )
                return palette[((kotlin.math.floor(boardPos / 2f).toInt() * 7919) % palette.size + palette.size) % palette.size]
            }
            if (tf == Float.MAX_VALUE) return intArrayOf(200, 190, 170)   // wall
            val x = cam[0] + wd[0] * tf; val y = cam[1] + wd[1] * tf
            val cx = x.coerceIn(radius, 40f - radius); val cy = y.coerceIn(radius, 20f - radius)
            val inRink = x in 0f..40f && y in 0f..20f && hypot(x - cx, y - cy) <= radius
            if (inRink && centreLine && abs(x - 20f) < 0.05f) return intArrayOf(235, 235, 235)
            if (inRink) return courtBlue
            hall?.let { if (x < it[0] || y < it[1] || x > it[2] || y > it[3]) return intArrayOf(200, 190, 170) }
            return outside
        }

        fun frame(width: Int = 640): AnalysisFrame {
            val height = (width / PanoramaGeometry.panoramaAspect(fish)).toInt()
            val px = ByteArray(width * height * 4)
            val noise = Random(3)
            for (yy in 0 until height) for (xx in 0 until width) {
                val c = colour((xx + 0.5f) / width, (yy + 0.5f) / height)
                val o = (yy * width + xx) * 4
                val nz = if (c.sum() == 0) 0 else noise.nextInt(-6, 7)
                for (k in 0..2) px[o + k] = (c[k] + nz).coerceIn(0, 255).toByte()
                px[o + 3] = 255.toByte()
            }
            return AnalysisFrame(width, height, px, 0L)
        }
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /** Median court-position error (m) over a grid, allowing any of the 4 orientations. */
    private fun medianError(hall: Hall, cal: CourtCalibration): Float {
        val pts = (0..6).flatMap { i -> (0..4).map { j -> (2f + 6f * i) to (2f + 4f * j) } }
        val est = pts.map { (x, y) ->
            val q = hall.pano(x, y)
            cal.panoramaToCourt(q[0], q[1], fish)?.let { floatArrayOf(it[0] * 40f, it[1] * 20f) } ?: floatArrayOf(-99f, -99f)
        }
        var best = Float.MAX_VALUE
        for (fx in 0..1) for (fy in 0..1) {
            val errs = pts.indices.map { k ->
                val ex = if (fx == 1) 40f - est[k][0] else est[k][0]
                val ey = if (fy == 1) 20f - est[k][1] else est[k][1]
                hypot(ex - pts[k].first, ey - pts[k].second)
            }.sorted()
            best = minOf(best, errs[errs.size / 2])
        }
        return best
    }

    private fun check(hall: Hall, maxError: Float) {
        val res = CourtDetector.detect(hall.frame(), fish)
        assertNotNull(res.calibration, res.message)
        assertTrue(res.fit >= CourtDetector.MIN_FIT, "fit ${res.fit}")
        val err = medianError(hall, res.calibration!!)
        assertTrue(err < maxError, "median court error $err m (${res.message})")
    }

    @Test
    fun `finds the rink from behind a goal`() =
        check(Hall(floatArrayOf(-3f, 10f, 4f), 0f, 18f, hallBrown), 1.5f)

    @Test
    fun `finds the rink from behind a goal when the hall floor has the same colour`() =
        check(Hall(floatArrayOf(-3f, 10f, 4f), 0f, 18f, courtBlue), 1.5f)

    @Test
    fun `finds the rink from a corner`() =
        check(Hall(floatArrayOf(-3f, -3f, 4f), Math.toDegrees(atan2(13.0, 23.0)).toFloat(), 15f, courtBlue), 3.5f)

    @Test
    fun `finds the rink from the side`() =
        check(Hall(floatArrayOf(20f, -4f, 3f), 90f, 12f, hallBrown), 2f)

    @Test
    fun `black boards on a same-colour hall floor`() =
        check(Hall(floatArrayOf(-3f, 10f, 4f), 0f, 18f, courtBlue, board = intArrayOf(25, 25, 25)), 1.5f)

    @Test
    fun `sponsor-ad boards`() =
        check(Hall(floatArrayOf(-3f, 10f, 4f), 0f, 18f, courtBlue, ads = true), 1.5f)

    @Test
    fun `black boards, painted centre line and hall walls`() =
        check(Hall(floatArrayOf(-3f, 10f, 4f), 0f, 18f, hallBrown, board = intArrayOf(25, 25, 25),
            centreLine = true, hall = floatArrayOf(-8f, -6f, 48f, 26f)), 1.5f)

    @Test
    fun `corner with sponsor-ad boards in a walled hall`() =
        check(Hall(floatArrayOf(-3f, -3f, 4f), Math.toDegrees(atan2(13.0, 23.0)).toFloat(), 15f, hallBrown,
            ads = true, hall = floatArrayOf(-6f, -6f, 46f, 26f)), 3.5f)

    @Test
    fun `side view with sponsor-ad boards and a centre line`() =
        check(Hall(floatArrayOf(20f, -4f, 3f), 90f, 12f, hallBrown, ads = true, centreLine = true), 2.5f)

    @Test
    fun `no rink in a picture without boards`() {
        val w = 320; val h = 240
        val px = ByteArray(w * h * 4) { i -> if (i % 4 == 3) 255.toByte() else (if (i % 4 == 2) 170 else 80).toByte() }
        assertNull(CourtDetector.detect(AnalysisFrame(w, h, px, 0L), fish).calibration)
    }
}

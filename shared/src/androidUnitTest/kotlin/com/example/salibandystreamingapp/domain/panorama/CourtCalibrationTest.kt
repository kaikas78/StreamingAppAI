package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class CourtCalibrationTest {

    private val fish = PanoramaParams(hfovDeg = 150f, mainLens = LensType.FISHEYE, remoteEnabled = false)

    /**
     * Camera at [cam] (metres: X along the court, Y across, Z up) heading [yawDeg] from +X
     * towards +Y and tilted [pitchDeg] down. Returns the camera-frame direction of [pt].
     */
    private class Cam(val cam: FloatArray, yawDeg: Float, pitchDeg: Float) {
        private val y = PanoramaGeometry.rad(yawDeg)
        private val pt = PanoramaGeometry.rad(-pitchDeg)
        private val f = floatArrayOf(cos(y) * cos(pt), sin(y) * cos(pt), sin(pt))
        private val r = floatArrayOf(sin(y), -cos(y), 0f)
        private val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
        fun dir(x: Float, yy: Float, z: Float = 0f): FloatArray {
            val v = floatArrayOf(x - cam[0], yy - cam[1], z - cam[2])
            fun dot(a: FloatArray) = a[0] * v[0] + a[1] * v[1] + a[2] * v[2]
            return floatArrayOf(dot(r), dot(u), dot(f))
        }
    }

    private fun pano(d: FloatArray) = PanoramaGeometry.directionToPanorama(d, fish).let { it[0] to it[1] }

    private val behindGoal = Cam(floatArrayOf(-3f, 10f, 4f), 0f, 18f)
    private val corner = Cam(floatArrayOf(-3f, -3f, 4f), Math.toDegrees(atan2(13.0, 23.0)).toFloat(), 15f)

    @Test
    fun `corner calibration maps court points back exactly`() {
        val taps = listOf(0f to 0f, 0f to 20f, 40f to 20f, 40f to 0f).map { (x, y) -> pano(corner.dir(x, y)) }
        val cal = CourtCalibration.fromPanoramaPoints(taps, fish)
        assertNotNull(cal)
        for ((x, y) in listOf(5f to 3f, 20f to 10f, 33f to 17f)) {
            val (pu, pv) = pano(corner.dir(x, y))
            val c = cal!!.panoramaToCourt(pu, pv, fish)!!
            assertEquals(x / 40f, c[0], 0.01f); assertEquals(y / 20f, c[1], 0.01f)
        }
    }

    @Test
    fun `second end tapped the other way round is fixed`() {
        val taps = listOf(0f to 0f, 0f to 20f, 40f to 0f, 40f to 20f).map { (x, y) -> pano(corner.dir(x, y)) }
        val cal = CourtCalibration.fromPanoramaPoints(taps, fish)!!
        val (pu, pv) = pano(corner.dir(30f, 5f))
        val c = cal.panoramaToCourt(pu, pv, fish)!!
        assertEquals(0.75f, c[0], 0.01f); assertEquals(0.25f, c[1], 0.01f)
    }

    @Test
    fun `behind a goal the far end and centre line are enough`() {
        // Near corners are outside a 150° picture from 3 m behind the end line.
        assertTrue(pano(behindGoal.dir(0f, 0f)).first > 1f)
        val taps = listOf(40f to 20f, 40f to 0f, 20f to 0f, 20f to 20f).map { (x, y) -> pano(behindGoal.dir(x, y)) }
        val cal = CourtCalibration.fromPanoramaPoints(taps, fish, secondPairAtCentre = true)!!
        // Court frame starts at the far end: real (X, Y) → (40 − X, 20 − Y).
        for ((x, y) in listOf(5f to 10f, 15f to 4f, 35f to 16f)) {
            val (pu, pv) = pano(behindGoal.dir(x, y))
            val c = cal.panoramaToCourt(pu, pv, fish)!!
            assertEquals((40f - x) / 40f, c[0], 0.01f); assertEquals((20f - y) / 20f, c[1], 0.01f)
        }
    }

    @Test
    fun `points above the floor horizon are not on the court`() {
        val taps = listOf(0f to 0f, 0f to 20f, 40f to 20f, 40f to 0f).map { (x, y) -> pano(corner.dir(x, y)) }
        val cal = CourtCalibration.fromPanoramaPoints(taps, fish)!!
        assertNull(cal.panoramaToCourt(0.5f, 0.02f, fish)?.takeIf { it[0] in 0f..1f && it[1] in 0f..1f })
    }

    @Test
    fun `serialize round-trips`() {
        val taps = listOf(40f to 20f, 40f to 0f, 20f to 0f, 20f to 20f).map { (x, y) -> pano(behindGoal.dir(x, y)) }
        val cal = CourtCalibration.fromPanoramaPoints(taps, fish, secondPairAtCentre = true)!!
        val back = CourtCalibration.parse(cal.serialize())!!
        assertTrue(back.secondPairAtCentre)
        val a = cal.courtToPanorama(0.3f, 0.4f, fish); val b = back.courtToPanorama(0.3f, 0.4f, fish)
        assertEquals(a[0], b[0], 1e-4f); assertEquals(a[1], b[1], 1e-4f)
    }

    @Test
    fun `behind a goal far play is framed tighter than near play and stays in the crop`() {
        // Court frame from the far end (real X = 40 → u = 0).
        val cal = CourtCalibration.fromDirections(
            listOf(40f to 20f, 40f to 0f, 0f to 0f, 0f to 20f).map { (x, y) -> behindGoal.dir(x, y) }, 40f, 20f,
        )!!
        val far = CourtFraming.frameStrip(cal, fish, 0.15f, 0.5f)    // play 6 m from the far end
        val near = CourtFraming.frameStrip(cal, fish, 0.85f, 0.5f)
        assertTrue(far[2] < near[2], "far ${far[2]} near ${near[2]}")
        val r = PanoramaGeometry.fitRect(far[0], far[1], far[2], fish)
        for (x in listOf(30f, 34f, 38f)) for (y in listOf(2f, 10f, 18f)) for (z in listOf(0f, 1.8f)) {
            val (pu, pv) = pano(behindGoal.dir(x, y, z))
            assertTrue(pu in r.left..r.right && pv in r.top..r.bottom, "($x,$y,$z) outside crop")
        }
    }

    @Test
    fun `detections move into the court frame and off-court ones are dropped`() {
        val cal = CourtCalibration.fromDirections(
            listOf(0f to 0f, 0f to 20f, 40f to 20f, 40f to 0f).map { (x, y) -> corner.dir(x, y) }, 40f, 20f,
        )!!
        val (pu, pv) = pano(corner.dir(10f, 5f))
        val (bu, bv) = pano(corner.dir(-6f, 25f))   // a spectator outside the boards
        val dets = listOf(
            Detection(DetectionKind.PERSON, 0.9f, pu, pv - 0.02f, 0.01f, 0.04f, team = 1),
            Detection(DetectionKind.PERSON, 0.9f, bu, bv - 0.02f, 0.01f, 0.04f),
        )
        val out = CourtFraming.toCourtFrame(dets, cal, fish)
        assertEquals(1, out.size)
        assertEquals(0.25f, out[0].centerX, 0.01f); assertEquals(0.25f, out[0].centerY, 0.01f)
        assertEquals(1, out[0].team)
        assertTrue(hypot(out[0].centerX - 0.25f, out[0].centerY - 0.25f) < 0.02f)
    }
}

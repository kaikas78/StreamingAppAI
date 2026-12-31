package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SeamCalibratorTest {

    // ── synthetic "court" seen by both phones ───────────────────────────────

    private val blobs = Random(1).let { rnd -> List(120) { Triple(rnd.nextFloat(), rnd.nextFloat(), 0.004f + 0.01f * rnd.nextFloat()) } }

    /** Panorama-space test pattern: court-like lines, blobs and texture. */
    private fun scene(pu: Float, pv: Float): Float {
        var v = 0.35f + 0.25f * sin(pu * 60f) * sin(pv * 25f)
        for (c in floatArrayOf(0.2f, 0.35f, 0.5f, 0.62f, 0.8f)) v += 0.5f * exp(-sq((pu - c) / 0.003f))
        for (c in floatArrayOf(0.3f, 0.55f, 0.75f)) v += 0.5f * exp(-sq((pv - c) / 0.006f))
        for ((a, b, r) in blobs) v += 0.4f * exp(-(sq(pu - a) + sq(pv - b)) / sq(r))
        return v
    }

    private fun sq(x: Float) = x * x

    /** What a camera with [worldToCam] sees under the true calibration [p]. */
    private fun render(
        p: PanoramaParams, worldToCam: FloatArray, gain: Float = 1f, w: Int = 320, h: Int = 180,
        lens: PanoramaGeometry.Lens = PanoramaGeometry.mainLens(p),
    ): GrayImage {
        val camToWorld = PanoramaGeometry.transpose(worldToCam)
        val px = FloatArray(w * h)
        for (r in 0 until h) for (c in 0 until w) {
            val x = (c + 0.5f) / w * 2f - 1f
            val y = 1f - (r + 0.5f) / h * 2f
            val d = PanoramaGeometry.cameraDirection(camToWorld, x, y, p, lens)
            val (pu, pv) = PanoramaGeometry.directionToPanorama(d, p).let { it[0] to it[1] }
            px[r * w + c] = scene(pu, pv) * gain
        }
        return GrayImage(w, h, px)
    }

    private val truth = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 56f, mainIsLeft = true,
        remotePitchDeg = 2f, remoteRollDeg = -1.5f)
    private val mainView by lazy { render(truth, PanoramaGeometry.mainWorldToCamera(truth)) }
    private val remoteView by lazy { render(truth, PanoramaGeometry.remoteWorldToCamera(truth), gain = 0.7f) }

    // ── tests ────────────────────────────────────────────────────────────────

    @Test
    fun `recovers angle, tilt and roll from a rough start`() {
        val start = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 45f, mainIsLeft = true)
        val r = SeamCalibrator.calibrate(mainView, remoteView, start)
        assertTrue(r.success, "score ${r.score}")
        assertEquals(56f, r.params.yawSeparationDeg, 0.3f)
        assertEquals(2f, r.params.remotePitchDeg, 0.4f)
        assertEquals(-1.5f, r.params.remoteRollDeg, 0.6f)
        assertTrue(r.score > 0.9f)
    }

    @Test
    fun `finds a strongly rolled and tilted other phone`() {
        // Like the 2026-12-19 game: the other phone was rolled ~10°.
        val t = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 44f, mainIsLeft = true,
            remotePitchDeg = 4f, remoteRollDeg = -9f)
        val m = render(t, PanoramaGeometry.mainWorldToCamera(t))
        val rv = render(t, PanoramaGeometry.remoteWorldToCamera(t))
        val r = SeamCalibrator.calibrate(m, rv, PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 50f))
        assertTrue(r.success, "score ${r.score}")
        assertEquals(44f, r.params.yawSeparationDeg, 0.4f)
        assertEquals(4f, r.params.remotePitchDeg, 0.4f)
        assertEquals(-9f, r.params.remoteRollDeg, 0.6f)
    }

    @Test
    fun `detects which half this phone films`() {
        val start = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 45f, mainIsLeft = false)
        val r = SeamCalibrator.calibrate(mainView, remoteView, start)
        assertTrue(r.success)
        assertTrue(r.params.mainIsLeft)
    }

    @Test
    fun `measures brightness difference between the phones`() {
        val start = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 50f)
        val r = SeamCalibrator.calibrate(mainView, remoteView, start)
        assertEquals(1f / 0.7f, r.params.remoteGain, 0.05f)
    }

    @Test
    fun `still lines up the seam when the field of view is a bit off`() {
        val start = PanoramaParams(hfovDeg = 66f, yawSeparationDeg = 50f)
        val r = SeamCalibrator.calibrate(mainView, remoteView, start)
        assertTrue(r.success)
        assertTrue(r.score > 0.9f, "score ${r.score}")
        assertEquals(66f, r.params.hfovDeg, 0f)   // FOV is left as set
    }

    @Test
    fun `featureless pictures fail safely and keep the old calibration`() {
        val blank = GrayImage(320, 180, FloatArray(320 * 180) { 0.5f })
        val start = PanoramaParams(yawSeparationDeg = 50f)
        val r = SeamCalibrator.calibrate(blank, blank, start)
        assertFalse(r.success)
        assertEquals(start, r.params)
    }

    @Test
    fun `directionToPanorama inverts direction`() {
        val p = PanoramaParams()
        for ((pu, pv) in listOf(0.1f to 0.2f, 0.5f to 0.5f, 0.9f to 0.8f)) {
            val back = PanoramaGeometry.directionToPanorama(PanoramaGeometry.direction(pu, pv, p), p)
            assertTrue(abs(back[0] - pu) < 1e-4f && abs(back[1] - pv) < 1e-4f)
        }
    }

    @Test
    fun `aligns a fisheye action camera with a phone`() {
        val t = PanoramaParams(hfovDeg = 150f, mainLens = LensType.FISHEYE, remoteHfovDeg = 70f,
            yawSeparationDeg = 63f, mainIsLeft = true, remotePitchDeg = 3f, remoteRollDeg = -4f)
        val m = render(t, PanoramaGeometry.mainWorldToCamera(t), lens = PanoramaGeometry.mainLens(t))
        val rv = render(t, PanoramaGeometry.remoteWorldToCamera(t), lens = PanoramaGeometry.remoteLens(t))
        val start = t.copy(yawSeparationDeg = 55f, remotePitchDeg = 0f, remoteRollDeg = 0f)
        val r = SeamCalibrator.calibrate(m, rv, start, tryBothSides = false)
        assertTrue(r.success, "score ${r.score}")
        assertEquals(63f, r.params.yawSeparationDeg, 0.5f)
        assertEquals(3f, r.params.remotePitchDeg, 0.5f)
        assertEquals(-4f, r.params.remoteRollDeg, 1f)
    }
}

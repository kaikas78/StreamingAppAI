package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin

class PanoramaGeometryTest {

    private val params = PanoramaParams(hfovDeg = 70f, yawSeparationDeg = 50f, mainIsLeft = true)

    private fun dirAtYaw(deg: Float): FloatArray {
        val r = PanoramaGeometry.rad(deg)
        return floatArrayOf(sin(r), 0f, cos(r))
    }

    @Test
    fun `left camera centre maps to uv centre`() {
        val uv = PanoramaGeometry.cameraUv(PanoramaGeometry.mainWorldToCamera(params), dirAtYaw(-25f), params)
        assertNotNull(uv)
        assertEquals(0.5f, uv!!.u, 1e-4f)
        assertEquals(0.5f, uv.v, 1e-4f)
        assertEquals(1f, uv.weight, 1e-4f)
    }

    @Test
    fun `direction behind the camera is invalid`() {
        assertNull(PanoramaGeometry.cameraUv(PanoramaGeometry.mainWorldToCamera(params), dirAtYaw(155f), params))
    }

    @Test
    fun `panorama centre is seen by both cameras in the overlap`() {
        val s = PanoramaGeometry.sample(0.5f, 0.5f, params)
        assertNotNull(s.main)
        assertNotNull(s.remote)
        assertTrue(s.main!!.weight + s.remote!!.weight > 0f)
        // Main is left, so the centre is on its right edge side (x > 0) and the remote's left side (x < 0).
        assertTrue(s.main.x > 0f)
        assertTrue(s.remote.x < 0f)
    }

    @Test
    fun `far edges are covered only by the edge camera`() {
        val left = PanoramaGeometry.sample(0.02f, 0.5f, params)
        assertNotNull(left.main); assertNull(left.remote)
        val right = PanoramaGeometry.sample(0.98f, 0.5f, params)
        assertNull(right.main); assertNotNull(right.remote)
    }

    @Test
    fun `mainIsLeft false swaps sides`() {
        val p = params.copy(mainIsLeft = false)
        val left = PanoramaGeometry.sample(0.02f, 0.5f, p)
        assertNull(left.main); assertNotNull(left.remote)
    }

    @Test
    fun `remote pitch moves the remote image vertically`() {
        val p = params.copy(remotePitchDeg = 5f)
        val s = PanoramaGeometry.sample(0.9f, 0.5f, p)
        // Remote looks up, so the horizon appears below its centre.
        assertTrue(s.remote!!.y < 0f)
    }

    @Test
    fun `panorama is wider than a single camera`() {
        assertTrue(PanoramaGeometry.panoramaAspect(params) > 16f / 9f)
    }

    @Test
    fun `main coverage spans the left part`() {
        val c = PanoramaGeometry.mainCoverage(params)
        assertEquals(0f, c.start, 1e-4f)
        assertEquals(70f / 120f, c.endInclusive, 1e-4f)
    }

    @Test
    fun `fitRect keeps crop inside panorama`() {
        val r = PanoramaGeometry.fitRect(0.99f, 0.5f, 0.5f, params)
        assertTrue(r.right <= 1f + 1e-5f)
        assertTrue(r.left >= -1e-5f)
        assertTrue(r.top >= -1e-5f && r.bottom <= 1f + 1e-5f)
    }

    @Test
    fun `fitRect keeps output aspect`() {
        val r = PanoramaGeometry.fitRect(0.5f, 0.5f, 0.5f, params, outputAspect = 16f / 9f)
        val pixelAspect = r.widthFraction * PanoramaGeometry.panoramaAspect(params) / r.heightFraction
        assertEquals(16f / 9f, pixelAspect, 1e-3f)
    }

    @Test
    fun `fitRect shrinks a crop that would be taller than the panorama`() {
        val r = PanoramaGeometry.fitRect(0.5f, 0.5f, 1f, params)
        assertEquals(PanoramaGeometry.safeVerticalFraction(params), r.heightFraction, 1e-5f)
        assertTrue(r.widthFraction < 1f)
    }

    @Test
    fun `crop never reaches the uncovered top and bottom corners`() {
        val r = PanoramaGeometry.fitRect(0.5f, 0.99f, 1f, params)
        // Every point of the crop's bottom edge must be covered by some camera.
        for (i in 0..20) {
            val pu = r.left + r.widthFraction * i / 20f
            val s = PanoramaGeometry.sample(pu.coerceIn(0.001f, 0.999f), r.bottom - 1e-4f, params)
            assertTrue(s.main != null || s.remote != null, "uncovered at pu=$pu")
        }
    }

    @Test
    fun `seam is an even blend exactly in the middle of the overlap`() {
        val (wm, wr) = PanoramaGeometry.seamWeights(PanoramaGeometry.sample(0.5f, 0.5f, params), params)
        assertEquals(0.5f, wm, 1e-3f)
        assertEquals(0.5f, wr, 1e-3f)
    }

    @Test
    fun `away from the seam only one camera is used`() {
        // Still inside the overlap, but clearly on the main (left) camera's side.
        val s = PanoramaGeometry.sample(0.44f, 0.5f, params)
        assertNotNull(s.main); assertNotNull(s.remote)
        val (wm, wr) = PanoramaGeometry.seamWeights(s, params)
        assertEquals(1f, wm, 1e-6f)
        assertEquals(0f, wr, 1e-6f)
    }

    @Test
    fun `lost remote feed gives main camera only`() {
        val (wm, wr) = PanoramaGeometry.seamWeights(PanoramaGeometry.sample(0.5f, 0.5f, params), params, remoteActive = false)
        assertEquals(1f, wm); assertEquals(0f, wr)
    }
}

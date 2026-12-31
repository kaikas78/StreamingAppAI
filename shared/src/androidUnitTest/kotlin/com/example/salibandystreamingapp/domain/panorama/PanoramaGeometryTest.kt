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

    // ── action camera (fisheye) and mixed rigs ─────────────────────────────

    private val actionOnly = PanoramaParams(hfovDeg = 150f, mainLens = LensType.FISHEYE, remoteEnabled = false)
    private val wifiOnly = PanoramaParams(remoteHfovDeg = 150f, remoteLens = LensType.FISHEYE, mainEnabled = false)
    private val actionPlusPhone = PanoramaParams(
        hfovDeg = 150f, mainLens = LensType.FISHEYE, remoteHfovDeg = 70f, yawSeparationDeg = 60f,
    )

    @Test
    fun `fisheye projection and ray are inverse`() {
        val lens = PanoramaGeometry.Lens(150f, LensType.FISHEYE, 16f / 9f)
        val v = FloatArray(3); val xy = FloatArray(2)
        for (x in listOf(-0.9f, -0.3f, 0f, 0.4f, 0.95f)) for (y in listOf(-0.9f, 0f, 0.5f, 0.9f)) {
            PanoramaGeometry.rayInto(lens, x, y, v)
            assertTrue(PanoramaGeometry.projectInto(lens, v[0], v[1], v[2], xy))
            assertEquals(x, xy[0], 1e-4f); assertEquals(y, xy[1], 1e-4f)
        }
    }

    @Test
    fun `fisheye sees 70 degrees off axis where a phone cannot`() {
        val fish = PanoramaGeometry.Lens(150f, LensType.FISHEYE, 16f / 9f)
        val phone = PanoramaGeometry.Lens(70f, LensType.RECTILINEAR, 16f / 9f)
        val d = dirAtYaw(70f); val xy = FloatArray(2)
        assertTrue(PanoramaGeometry.projectInto(fish, d[0], d[1], d[2], xy))
        assertEquals(70f / 75f, xy[0], 1e-3f)   // equidistant: angle / half-FOV
        assertTrue(!PanoramaGeometry.projectInto(phone, d[0], d[1], d[2], xy))
    }

    @Test
    fun `action camera alone spans its own field of view`() {
        assertEquals(PanoramaGeometry.rad(150f), PanoramaGeometry.panoramaHfovRad(actionOnly), 1e-4f)
        val s = PanoramaGeometry.sample(0.5f, 0.5f, actionOnly)
        assertNotNull(s.main); assertNull(s.remote)
        assertEquals(0f, s.main!!.x, 1e-3f)
    }

    @Test
    fun `wifi action camera alone uses the remote slot only`() {
        val s = PanoramaGeometry.sample(0.5f, 0.5f, wifiOnly)
        assertNull(s.main); assertNotNull(s.remote)
        assertEquals(0f..1f, PanoramaGeometry.coverageWithoutRemote(wifiOnly))
    }

    @Test
    fun `crop never shows uncovered corners with fisheye or mixed lenses`() {
        for (p in listOf(actionOnly, wifiOnly, actionPlusPhone, actionPlusPhone.copy(mainIsLeft = false))) {
            for (cx in listOf(0f, 0.3f, 0.5f, 0.8f, 1f)) for (w in listOf(0.2f, 0.5f, 1f)) for (cy in listOf(0f, 0.5f, 1f)) {
                val r = PanoramaGeometry.fitRect(cx, cy, w, p)
                for (i in 0..10) for (j in 0..6) {
                    val pu = (r.left + r.widthFraction * i / 10f).coerceIn(0.001f, 0.999f)
                    val pv = r.top + r.heightFraction * j / 6f
                    val s = PanoramaGeometry.sample(pu, pv, p)
                    assertTrue(s.main != null || s.remote != null, "uncovered at $pu,$pv for $p")
                }
            }
        }
    }

    @Test
    fun `a fisheye crop can still zoom out to most of the court`() {
        val widest = PanoramaGeometry.fitRect(0.5f, 0.5f, 1f, actionOnly)
        assertTrue(widest.widthFraction > 0.8f, "widest crop ${widest.widthFraction}")
    }
}

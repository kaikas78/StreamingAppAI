package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class CourtAndBlobTest {

    private val w = 640
    private val h = 240

    /**
     * A hall: light-blue wall (almost floor-coloured) at the top, a dark advert band,
     * the light-blue floor between 10 % and 90 % of the width, orange stands around it.
     */
    private fun hall(): ByteArray {
        val px = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val fy = y.toFloat() / h; val fx = x.toFloat() / w
            val (r, g, b) = when {
                fy < 0.30f -> Triple(165, 195, 225)                 // wall, close to floor colour
                fy < 0.35f -> Triple(20, 20, 20)                     // boards / adverts
                fy < 0.90f && fx in 0.10f..0.90f -> Triple(170, 200, 230)   // floor
                else -> Triple(200, 120, 60)                         // stands
            }
            val o = (y * w + x) * 4
            px[o] = r.toByte(); px[o + 1] = g.toByte(); px[o + 2] = b.toByte(); px[o + 3] = 255.toByte()
        }
        return px
    }

    /** Paints a "player" with a blocky random pattern (6 px blocks, like shirt/shorts/limbs) into [px]. */
    private fun player(px: ByteArray, x0: Int, y0: Int, pw: Int, ph: Int, seed: Int) {
        val rnd = Random(seed)
        val block = 6
        val vals = Array(ph / block + 1) { IntArray(pw / block + 1) { rnd.nextInt(256) } }
        for (y in y0 until minOf(h, y0 + ph)) for (x in x0 until minOf(w, x0 + pw)) {
            val v = vals[(y - y0) / block][(x - x0) / block]
            val o = (y * w + x) * 4
            px[o] = v.toByte(); px[o + 1] = (255 - v).toByte(); px[o + 2] = (v / 2).toByte()
        }
    }

    private fun frame(px: ByteArray, t: Long) = AnalysisFrame(w, h, px, t)

    private fun readyCourt(): CourtModel {
        val court = CourtModel()
        repeat(12) { court.update(frame(hall(), it * 100L)) }
        return court
    }

    @Test
    fun `court model finds the floor and its ends`() {
        val court = readyCourt()
        assertTrue(court.isReady)
        val e = court.extents()
        assertNotNull(e)
        assertEquals(0.10f, e!!.left, 0.03f)
        assertEquals(0.90f, e.right, 0.03f)
    }

    @Test
    fun `floor-coloured wall behind the boards is not court`() {
        val court = readyCourt()
        assertTrue(court.isOnCourt(0.5f, 0.6f))
        assertFalse(court.isOnCourt(0.5f, 0.15f))   // wall
        assertFalse(court.isOnCourt(0.03f, 0.6f))   // stands beside the court
        assertFalse(court.isOnCourt(0.5f, 0.98f))   // stands below
    }

    @Test
    fun `a big near player counts no more than three far players`() {
        val det = MotionBlobDetector()
        val a = hall(); player(a, 100, 130, 80, 85, 1); player(a, 400, 90, 16, 24, 2)
        val b = hall(); player(b, 112, 130, 80, 85, 3); player(b, 412, 90, 16, 24, 4)
        det.detect(frame(a, 0), null)
        val found = det.detect(frame(b, 100), null)
        val near = found.count { it.centerX < 0.4f }
        val far = found.count { it.centerX > 0.55f }
        assertTrue(far >= 1, "far player missed: $found")
        assertTrue(near in 1..3, "near player counted $near times")
    }

    @Test
    fun `movement off the court is ignored`() {
        val court = readyCourt()
        val det = MotionBlobDetector()
        val a = hall(); player(a, 300, 120, 24, 40, 1); player(a, 20, 225, 40, 14, 2)   // on floor + in stands
        val b = hall(); player(b, 312, 120, 24, 40, 3); player(b, 32, 225, 40, 14, 4)
        det.detect(frame(a, 0), court)
        val found = det.detect(frame(b, 100), court)
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { abs(it.centerX - 0.49f) < 0.06f }, "kept an off-court blob: $found")
    }

    @Test
    fun `two far players side by side stay two players`() {
        val det = MotionBlobDetector()
        val a = hall(); player(a, 380, 90, 16, 24, 21); player(a, 440, 90, 16, 24, 22)
        val b = hall(); player(b, 392, 90, 16, 24, 23); player(b, 452, 90, 16, 24, 24)
        det.detect(frame(a, 0), null)
        val found = det.detect(frame(b, 100), null)
        assertEquals(2, found.map { (it.centerX * 100).toInt() }.distinct().size, "$found")
    }

    @Test
    fun `first frame gives nothing`() {
        assertTrue(MotionBlobDetector().detect(frame(hall(), 0), null).isEmpty())
    }
}

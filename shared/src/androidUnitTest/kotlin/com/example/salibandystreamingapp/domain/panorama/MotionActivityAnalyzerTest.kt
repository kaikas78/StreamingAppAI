package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MotionActivityAnalyzerTest {

    private val w = 256
    private val h = 96

    /** Grey frame with a white block spanning [x0, x1) columns over the lower half. */
    private fun frame(x0: Int, x1: Int, t: Long): AnalysisFrame {
        val px = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val o = (y * w + x) * 4
            val v = if (x in x0 until x1 && y >= h / 2) 255 else 80
            px[o] = v.toByte(); px[o + 1] = v.toByte(); px[o + 2] = v.toByte(); px[o + 3] = 255.toByte()
        }
        return AnalysisFrame(w, h, px, t)
    }

    @Test
    fun `first frame has no energy`() {
        val p = MotionActivityAnalyzer().analyze(frame(10, 20, 0))
        assertEquals(0f, p.totalEnergy, 0f)
    }

    @Test
    fun `static scene stays below noise floor`() {
        val a = MotionActivityAnalyzer()
        a.analyze(frame(10, 20, 0))
        assertEquals(0f, a.analyze(frame(10, 20, 100)).totalEnergy, 0f)
    }

    @Test
    fun `moving block on the right gives a right centroid`() {
        val a = MotionActivityAnalyzer()
        a.analyze(frame(180, 200, 0))
        val p = a.analyze(frame(200, 220, 100))
        assertTrue(p.totalEnergy > 0f)
        assertTrue(MotionActivityAnalyzer.centroid(p)!! > 0.6f)
    }

    @Test
    fun `size change resets the baseline`() {
        val a = MotionActivityAnalyzer()
        a.analyze(frame(10, 20, 0))
        val other = AnalysisFrame(128, 48, ByteArray(128 * 48 * 4), 100)
        assertEquals(0f, a.analyze(other).totalEnergy, 0f)
    }
}

package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActionFocusEstimatorTest {

    private fun person(x: Float, y: Float = 0.6f, conf: Float = 0.8f) =
        Detection(DetectionKind.PERSON, conf, x, y, 0.02f, 0.10f)

    private fun ball(x: Float, y: Float = 0.7f, conf: Float = 0.6f) =
        Detection(DetectionKind.BALL, conf, x, y, 0.005f, 0.01f)

    private fun motionAt(column: Int, energy: Float = 500f): MotionProfile {
        val cols = FloatArray(64); cols[column] = energy
        return MotionProfile(cols, energy)
    }

    @Test
    fun `ball has priority over players`() {
        val e = ActionFocusEstimator()
        val t = e.estimate(listOf(person(0.2f), person(0.25f), person(0.3f), ball(0.7f)), null, 0)
        assertEquals(FocusSource.BALL, t!!.source)
        assertEquals(0.7f, t.x, 1e-5f)
    }

    @Test
    fun `ball is held briefly then expires to players`() {
        val e = ActionFocusEstimator()
        e.estimate(listOf(ball(0.7f)), null, 0)
        val players = listOf(person(0.2f), person(0.25f), person(0.3f))
        assertEquals(FocusSource.BALL, e.estimate(players, null, 500)!!.source)
        assertEquals(FocusSource.PLAYERS, e.estimate(players, null, 1_500)!!.source)
    }

    @Test
    fun `low confidence ball is ignored`() {
        val e = ActionFocusEstimator()
        val t = e.estimate(listOf(ball(0.7f, conf = 0.1f), person(0.2f), person(0.3f), person(0.4f)), null, 0)
        assertEquals(FocusSource.PLAYERS, t!!.source)
    }

    @Test
    fun `spectators above the court band are ignored`() {
        val e = ActionFocusEstimator()
        // Feet at y = 0.05 + 0.05 = 0.10 < courtTop 0.15
        val crowd = (0..9).map { person(0.9f, y = 0.05f) }
        val players = listOf(person(0.2f), person(0.3f), person(0.4f))
        val t = e.estimate(crowd + players, null, 0)
        assertEquals(0.3f, t!!.x, 1e-5f)
    }

    @Test
    fun `players target is the median x`() {
        val e = ActionFocusEstimator(ActionFocusEstimator.Config(motionBlend = 0f))
        val t = e.estimate(listOf(person(0.1f), person(0.4f), person(0.45f), person(0.5f), person(0.95f)), null, 0)
        assertEquals(0.45f, t!!.x, 1e-5f)
    }

    @Test
    fun `motion is the fallback`() {
        val e = ActionFocusEstimator()
        val t = e.estimate(emptyList(), motionAt(50), 0)
        assertNotNull(t)
        assertEquals(FocusSource.MOTION, t!!.source)
        assertTrue(t.x > 0.5f)
    }

    @Test
    fun `weak motion is ignored`() {
        val e = ActionFocusEstimator()
        assertNull(e.estimate(emptyList(), motionAt(50, energy = 1f), 0))
    }

    @Test
    fun `frame is wide enough for most players`() {
        val e = ActionFocusEstimator()
        val players = listOf(0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f).map { person(it) }
        val t = e.estimate(players, null, 0)!!
        assertTrue(t.widthFraction >= 0.6f, "width ${t.widthFraction}")
    }

    @Test
    fun `following the ball does not zoom in on the carrier`() {
        val e = ActionFocusEstimator()
        val players = listOf(0.2f, 0.4f, 0.5f, 0.6f, 0.8f).map { person(it) }
        val t = e.estimate(players + ball(0.5f), null, 0)!!
        assertEquals(FocusSource.BALL, t.source)
        assertTrue(t.widthFraction >= 0.5f)
    }

    @Test
    fun `lead room is ahead of a carrier moving right`() {
        val e = ActionFocusEstimator()
        var t: FocusTarget? = null
        var x = 0.3f
        for (i in 0 until 8) { t = e.estimate(listOf(ball(x)), null, i * 100L); x += 0.05f }
        val ballX = x - 0.05f
        assertTrue(t!!.x > ballX + 0.03f, "target ${t.x} vs ball $ballX")
    }

    @Test
    fun `lead room is ahead of a carrier moving left`() {
        val e = ActionFocusEstimator()
        var t: FocusTarget? = null
        var x = 0.7f
        for (i in 0 until 8) { t = e.estimate(listOf(ball(x)), null, i * 100L); x -= 0.05f }
        val ballX = x + 0.05f
        assertTrue(t!!.x < ballX - 0.03f, "target ${t.x} vs ball $ballX")
    }

    @Test
    fun `no lead when play is still`() {
        val e = ActionFocusEstimator()
        var t: FocusTarget? = null
        for (i in 0 until 8) t = e.estimate(listOf(ball(0.5f)), null, i * 100L)
        assertEquals(0.5f, t!!.x, 1e-4f)
    }

    @Test
    fun `lead off when tuning lead is zero`() {
        val e = ActionFocusEstimator(FollowTuning(lead = 0f).estimatorConfig())
        var t: FocusTarget? = null
        var x = 0.3f
        for (i in 0 until 8) { t = e.estimate(listOf(ball(x)), null, i * 100L); x += 0.05f }
        assertEquals(x - 0.05f, t!!.x, 1e-4f)
    }

    @Test
    fun `nothing yields null`() {
        assertNull(ActionFocusEstimator().estimate(emptyList(), null, 0))
    }
}

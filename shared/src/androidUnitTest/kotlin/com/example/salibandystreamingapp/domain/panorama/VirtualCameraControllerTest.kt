package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class VirtualCameraControllerTest {

    private val config = VirtualCameraController.Config()
    private fun target(x: Float, w: Float = 0.6f) = FocusTarget(x, 0.5f, w, FocusSource.PLAYERS)

    /** Runs [seconds] of 30 fps updates and returns the last output. */
    private fun VirtualCameraController.run(t: FocusTarget?, seconds: Float, startSec: Double = 0.0): VirtualCameraController.Output {
        val dt = 1f / 30f
        var now = startSec
        var out = update(t, dt, now)
        val steps = (seconds / dt).toInt()
        repeat(steps - 1) { now += dt; out = update(t, dt, now) }
        return out
    }

    @Test
    fun `target inside dead zone does not move the camera`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.6f) }
        val out = c.run(target(0.5f + config.deadZoneFraction * 0.6f * 0.5f), 2f)
        assertEquals(0.5f, out.x, 1e-5f)
    }

    @Test
    fun `moves toward a far target without overshooting`() {
        val c = VirtualCameraController(config).apply { reset(0.3f, 0.6f) }
        var last = 0.3f
        val dt = 1f / 30f
        var now = 0.0
        repeat(300) {
            val out = c.update(target(0.8f), dt, now)
            assertTrue(out.x >= last - 1e-6f, "never moves backwards")
            assertTrue(out.x <= 0.8f + 1e-6f, "never overshoots")
            last = out.x
            now += dt
        }
        assertEquals(0.8f, last, 1e-3f)
    }

    @Test
    fun `pan speed is capped`() {
        val c = VirtualCameraController(config).apply { reset(0.0f, 0.6f) }
        val out = c.update(target(1.0f), 0.1f, 0.0)
        assertTrue(abs(out.x - 0.0f) <= config.maxPanSpeed * 0.1f + 1e-5f)
    }

    @Test
    fun `manual aim overrides auto follow then expires`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.6f) }
        c.aimAt(0.2f, nowSec = 0.0)
        val during = c.run(target(0.9f), 3f, startSec = 0.0)
        assertEquals(FocusSource.MANUAL, during.source)
        assertTrue(during.x < 0.3f)
        val after = c.run(target(0.9f), 4f, startSec = config.manualHoldSec + 0.1)
        assertEquals(FocusSource.PLAYERS, after.source)
        assertTrue(after.x > 0.6f)
    }

    @Test
    fun `null target holds position`() {
        val c = VirtualCameraController(config).apply { reset(0.4f, 0.6f) }
        val out = c.run(null, 2f)
        assertEquals(0.4f, out.x, 1e-5f)
    }

    @Test
    fun `allowed range clamps the target`() {
        val c = VirtualCameraController(config).apply { reset(0.3f, 0.6f); allowedRange = 0f..0.5f }
        val out = c.run(target(0.95f), 6f)
        assertTrue(out.x <= 0.5f + 1e-5f)
    }

    @Test
    fun `zoom follows target width beyond its dead zone`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.9f) }
        val out = c.run(target(0.5f, w = 0.6f), 6f)
        assertEquals(0.6f, out.widthFraction, 1e-3f)
    }

    @Test
    fun `never zooms in past minWidth`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.9f) }
        val out = c.run(target(0.5f, w = 0.1f), 6f)
        assertEquals(config.minWidth, out.widthFraction, 1e-3f)
    }

    @Test
    fun `vertical framing follows the players slowly`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.6f) }
        val up = FocusTarget(0.5f, 0.35f, 0.6f, FocusSource.PLAYERS)
        val after1s = c.run(up, 1f)
        assertTrue(abs(after1s.y - config.centerY) <= config.maxTiltSpeed * 1f + 1e-4f)
        val after10s = c.run(up, 10f, startSec = 1.0)
        assertEquals(0.35f, after10s.y, 2e-3f)
    }

    @Test
    fun `small vertical changes are ignored`() {
        val c = VirtualCameraController(config).apply { reset(0.5f, 0.6f) }
        val out = c.run(FocusTarget(0.5f, config.centerY + config.tiltDeadZone * 0.5f, 0.6f, FocusSource.PLAYERS), 5f)
        assertEquals(config.centerY, out.y, 1e-5f)
    }

    @Test
    fun `higher follow speed reaches a far target sooner`() {
        val slow = VirtualCameraController(FollowTuning(speed = 0f).controllerConfig()).apply { reset(0.2f, 0.6f) }
        val fast = VirtualCameraController(FollowTuning(speed = 1f).controllerConfig()).apply { reset(0.2f, 0.6f) }
        val s = slow.run(target(0.9f), 0.5f)
        val f = fast.run(target(0.9f), 0.5f)
        assertTrue(f.x > s.x + 0.1f)
    }
}

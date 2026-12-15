package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs

/**
 * Moves the virtual camera like a calm human operator:
 *  - a **dead zone** (relative to the current crop width) so small back-and-forth
 *    play doesn't make the picture wobble;
 *  - a **critically damped spring** (Unity-style SmoothDamp) so pans ease in/out
 *    and never overshoot;
 *  - a hard **max pan / zoom speed** so a mis-detection can't whip the picture
 *    across the court;
 *  - **manual override**: [aimAt] wins over auto-follow for [Config.manualHoldSec].
 *
 * Pure logic; time is passed in so it is fully unit-testable. Not thread-safe —
 * call from one coroutine.
 */
class VirtualCameraController(config: Config = Config()) {

    /** Swap at runtime (e.g. from [FollowTuning]); takes effect on the next [update]. */
    var config: Config = config

    data class Config(
        /** Dead zone half-width as a fraction of the current crop width. */
        val deadZoneFraction: Float = 0.06f,
        /** Relative width change below which zoom stays put. */
        val zoomDeadZone: Float = 0.12f,
        val smoothTimeSec: Float = 0.35f,
        /** Panorama widths per second. */
        val maxPanSpeed: Float = 1.0f,
        /** Crop-width fraction per second. */
        val maxZoomSpeed: Float = 0.40f,
        /** Narrowest crop (most zoom). Kept wide so most players stay in view. */
        val minWidth: Float = 0.50f,
        /** Widest crop; PanoramaGeometry.fitRect further limits it to the panorama height. */
        val maxWidth: Float = 1.0f,
        val manualHoldSec: Float = 5f,
        /** Vertical centre of the crop (court is usually slightly below the image centre). */
        val centerY: Float = 0.55f,
    )

    data class Output(val x: Float, val y: Float, val widthFraction: Float, val source: FocusSource?)

    private var x = 0.5f
    private var w = config.maxWidth
    private var vx = 0f
    private var vw = 0f
    private var lockedX = 0.5f
    private var lockedW = config.maxWidth
    private var lastSource: FocusSource? = null

    private var manualX: Float? = null
    private var manualW: Float? = null
    private var manualUntilSec = Double.NEGATIVE_INFINITY

    /** Optional limit on where the crop centre may go (e.g. main half only when the remote feed is lost). */
    var allowedRange: ClosedFloatingPointRange<Float> = 0f..1f

    fun reset(centerX: Float = 0.5f, widthFraction: Float = config.maxWidth) {
        x = centerX; lockedX = centerX
        w = widthFraction.coerceIn(config.minWidth, config.maxWidth); lockedW = w
        vx = 0f; vw = 0f
        manualX = null; manualW = null; manualUntilSec = Double.NEGATIVE_INFINITY
        lastSource = null
    }

    /** Operator tap: look at [targetX] (and optionally frame [widthFraction]) for the next [Config.manualHoldSec]. */
    fun aimAt(targetX: Float, nowSec: Double, widthFraction: Float? = null) {
        manualX = targetX.coerceIn(0f, 1f)
        manualW = widthFraction
        manualUntilSec = nowSec + config.manualHoldSec
    }

    fun isManualActive(nowSec: Double): Boolean = nowSec < manualUntilSec

    fun update(target: FocusTarget?, dtSec: Float, nowSec: Double): Output {
        if (dtSec <= 0f) return Output(x, config.centerY, w, lastSource)

        val manual = isManualActive(nowSec)
        val (wantX, wantW, source) = when {
            manual -> Triple(manualX ?: x, manualW ?: lockedW, FocusSource.MANUAL)
            target != null -> Triple(target.x, target.widthFraction, target.source)
            else -> Triple(null, null, lastSource)
        }
        lastSource = source

        if (wantX != null) {
            val clamped = wantX.coerceIn(allowedRange.start, allowedRange.endInclusive)
            // Manual aims bypass the dead zone — the operator meant exactly there.
            if (manual || abs(clamped - lockedX) > config.deadZoneFraction * w) lockedX = clamped
        }
        if (wantW != null) {
            val cw = wantW.coerceIn(config.minWidth, config.maxWidth)
            if (abs(cw - lockedW) > config.zoomDeadZone * lockedW) lockedW = cw
        }

        val nx = smoothDamp(x, lockedX, vx, config.maxPanSpeed, dtSec)
        x = nx.first; vx = nx.second
        val nw = smoothDamp(w, lockedW, vw, config.maxZoomSpeed, dtSec)
        w = nw.first; vw = nw.second

        return Output(x, config.centerY, w, source)
    }

    /**
     * Critically damped spring towards [target] with a hard per-step speed cap.
     * Returns (newValue, newVelocity). Never overshoots.
     */
    private fun smoothDamp(current: Float, target: Float, velocity: Float, maxSpeed: Float, dt: Float): Pair<Float, Float> {
        val omega = 2f / config.smoothTimeSec
        val k = omega * dt
        val exp = 1f / (1f + k + 0.48f * k * k + 0.235f * k * k * k)
        val change = current - target
        val temp = (velocity + omega * change) * dt
        var newVel = (velocity - omega * temp) * exp
        var out = target + (change + temp) * exp

        // No overshoot.
        if ((target - current > 0f) == (out > target)) {
            out = target
            newVel = 0f
        }
        // Hard speed cap.
        val maxStep = maxSpeed * dt
        val step = out - current
        if (abs(step) > maxStep) {
            out = current + if (step > 0) maxStep else -maxStep
            newVel = if (step > 0) maxSpeed else -maxSpeed
        }
        return out to newVel
    }
}

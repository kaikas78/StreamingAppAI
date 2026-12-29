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
 *  - **manual override**: [aimAt] wins over auto-follow for [Config.manualHoldSec];
 *  - **slow vertical following** that keeps the players vertically centred, like
 *    the operator in the O2U18 footage (who barely tilts).
 *
 * Defaults are calibrated from 11 manually filmed O2U18 games
 * (training/tools/analyze_camerawork.py, training/camerawork_report.json):
 * the operator lets play drift ±13–20 % of the frame off-centre before panning,
 * pans at most ~1 frame width/s, rarely zooms and hardly tilts.
 *
 * Pure logic; time is passed in so it is fully unit-testable. Not thread-safe —
 * call from one coroutine.
 */
class VirtualCameraController(config: Config = Config()) {

    /** Swap at runtime (e.g. from [FollowTuning]); takes effect on the next [update]. */
    var config: Config = config

    data class Config(
        /** Dead zone half-width as a fraction of the current crop width. */
        val deadZoneFraction: Float = 0.10f,
        /** Relative width change below which zoom stays put (operator zooms rarely). */
        val zoomDeadZone: Float = 0.25f,
        val smoothTimeSec: Float = 0.5f,
        /** Panorama widths per second. */
        val maxPanSpeed: Float = 0.9f,
        /** Crop-width fraction per second (operator: slow, ~0.12/s at p95). */
        val maxZoomSpeed: Float = 0.15f,
        /** Narrowest crop (most zoom). Kept wide so most players stay in view. */
        val minWidth: Float = 0.50f,
        /** Widest crop; PanoramaGeometry.fitRect further limits it to the panorama height. */
        val maxWidth: Float = 1.0f,
        val manualHoldSec: Float = 5f,
        /** Initial vertical centre of the crop (panorama units, 0 = top). */
        val centerY: Float = 0.55f,
        /** Vertical target changes smaller than this (panorama heights) are ignored. */
        val tiltDeadZone: Float = 0.06f,
        /** Panorama heights per second (operator tilts very little). */
        val maxTiltSpeed: Float = 0.06f,
        val tiltSmoothTimeSec: Float = 1.5f,
        /**
         * A new pan starts only after the target has stayed outside the dead zone this long.
         * Stops short flickers of the target from turning into back-and-forth pans.
         */
        val retargetDelaySec: Float = 0.3f,
    )

    data class Output(val x: Float, val y: Float, val widthFraction: Float, val source: FocusSource?)

    private var x = 0.5f
    private var w = config.maxWidth
    private var vx = 0f
    private var vw = 0f
    private var lockedX = 0.5f
    private var lockedW = config.maxWidth
    private var y = config.centerY
    private var vy = 0f
    private var lockedY = config.centerY
    private var retargetSinceSec: Double? = null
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
        y = config.centerY; lockedY = y; vy = 0f
        retargetSinceSec = null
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
        if (dtSec <= 0f) return Output(x, y, w, lastSource)

        val manual = isManualActive(nowSec)
        val (wantX, wantW, source) = when {
            manual -> Triple(manualX ?: x, manualW ?: lockedW, FocusSource.MANUAL)
            target != null -> Triple(target.x, target.widthFraction, target.source)
            else -> Triple(null, null, lastSource)
        }
        lastSource = source

        if (wantX != null) {
            val clamped = wantX.coerceIn(allowedRange.start, allowedRange.endInclusive)
            when {
                // Manual aims bypass the dead zone and the delay — the operator meant exactly there.
                manual -> { lockedX = clamped; retargetSinceSec = null }
                abs(clamped - lockedX) > config.deadZoneFraction * w -> {
                    val since = retargetSinceSec
                    if (config.retargetDelaySec <= 0f || (since != null && nowSec - since >= config.retargetDelaySec)) {
                        lockedX = clamped
                        retargetSinceSec = null
                    } else if (since == null) {
                        retargetSinceSec = nowSec
                    }
                }
                else -> retargetSinceSec = null
            }
        }
        if (wantW != null) {
            val cw = wantW.coerceIn(config.minWidth, config.maxWidth)
            if (abs(cw - lockedW) > config.zoomDeadZone * lockedW) lockedW = cw
        }

        // Vertical: follow the players' height only on auto targets, slowly.
        if (!manual && target != null && abs(target.y - lockedY) > config.tiltDeadZone) {
            lockedY = target.y.coerceIn(0f, 1f)
        }

        val nx = smoothDamp(x, lockedX, vx, config.maxPanSpeed, dtSec, config.smoothTimeSec)
        x = nx.first; vx = nx.second
        val nw = smoothDamp(w, lockedW, vw, config.maxZoomSpeed, dtSec, config.smoothTimeSec)
        w = nw.first; vw = nw.second
        val ny = smoothDamp(y, lockedY, vy, config.maxTiltSpeed, dtSec, config.tiltSmoothTimeSec)
        y = ny.first; vy = ny.second

        return Output(x, y, w, source)
    }

    /**
     * Critically damped spring towards [target] with a hard per-step speed cap.
     * Returns (newValue, newVelocity). Never overshoots.
     */
    private fun smoothDamp(
        current: Float, target: Float, velocity: Float, maxSpeed: Float, dt: Float, smoothTime: Float,
    ): Pair<Float, Float> {
        val omega = 2f / smoothTime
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

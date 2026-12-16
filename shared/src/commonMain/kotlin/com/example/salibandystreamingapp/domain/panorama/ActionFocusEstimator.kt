package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs

/**
 * Decides where the play is and how wide to frame it.
 *
 * **Subject**, in priority order:
 *  1. **Ball**: the best ball detection on the court, held for [Config.ballHoldMs]
 *     after it was last seen (sticks and legs often hide it).
 *  2. **Players**: the median x of people on the court (feet inside the court band,
 *     so spectators and the bench are ignored), lightly blended with motion.
 *  3. **Motion**: the centroid of [MotionProfile] when there's enough activity.
 *  4. Nothing → null (the controller holds its position).
 *
 * **Framing width**: zoomed out, wide enough for most players. The spread between
 * the 10th and 90th percentile of on-court players fills [Config.spreadShareOfFrame]
 * of the frame (≈44 %, as in the operator's footage), never narrower than
 * [Config.minWidth]. This also applies when following the
 * ball: the camera doesn't zoom in on the ball carrier.
 *
 * **Lead room**: the frame centre is shifted *ahead* of the subject in the
 * direction play is moving, so the carrier sits in the trailing half of the
 * picture. On a shot you see the goal and goalkeeper, not the space behind the
 * player. The shift grows with speed, up to [Config.leadFraction] of the frame
 * width, and is smoothed so it doesn't flip on small direction changes.
 *
 * Not thread-safe. Call [estimate] from one coroutine; [config] may be swapped
 * from another thread (reference assignment only).
 */
class ActionFocusEstimator(config: Config = Config()) {

    @Volatile var config: Config = config

    data class Config(
        val ballMinConfidence: Float = 0.30f,
        val personMinConfidence: Float = 0.40f,
        val ballHoldMs: Long = 1_000,
        /** Court band (fractions of panorama height). People whose feet are outside it are ignored. */
        val courtTop: Float = 0.15f,
        val courtBottom: Float = 0.99f,
        val minPlayers: Int = 3,
        /** 0 = players only, 1 = motion only. */
        val motionBlend: Float = 0.3f,
        val motionMinEnergy: Float = 40f,
        /** Narrowest frame (fraction of panorama width). Bigger = less zoom. */
        val minWidth: Float = 0.50f,
        val maxWidth: Float = 1.0f,
        /** Player-spread quantiles the frame should contain ("most players"). */
        val spreadLow: Float = 0.10f,
        val spreadHigh: Float = 0.90f,
        /**
         * Share of the frame width the players' 10–90 % spread should fill. Measured from the
         * operator's footage: moving players' IQR ≈ 23 % of the frame ⇒ 10–90 % ≈ 44 %.
         */
        val spreadShareOfFrame: Float = 0.44f,
        /** Max shift of the frame centre ahead of the subject, as a fraction of frame width (0 = off). */
        val leadFraction: Float = 0.22f,
        /** How far ahead (seconds of current speed) to aim before the cap applies. */
        val leadTimeSec: Float = 0.8f,
        /** Below this speed (panorama widths per second) there's no lead. */
        val minLeadSpeed: Float = 0.04f,
        val velocitySmoothing: Float = 0.35f,
        val leadSmoothing: Float = 0.25f,
    )

    private var lastBallX = 0f
    private var lastBallY = 0f
    private var lastBallAtMs = Long.MIN_VALUE

    private var prevX: Float? = null
    private var prevMs = 0L
    private var prevSource: FocusSource? = null
    private var velocity = 0f
    private var lead = 0f

    fun reset() {
        lastBallAtMs = Long.MIN_VALUE
        prevX = null
        prevSource = null
        velocity = 0f
        lead = 0f
    }

    fun estimate(detections: List<Detection>, motion: MotionProfile?, nowMs: Long): FocusTarget? {
        val c = config

        // Players on court, used both as a subject and for the framing width.
        val players = detections.filter {
            it.kind == DetectionKind.PERSON &&
                it.confidence >= c.personMinConfidence &&
                onCourt(it.centerY + it.height / 2f, c)
        }
        val xs = players.map { it.centerX }.sorted()
        // Operator keeps the players vertically centred, so frame height follows them.
        val playersY: Float? = if (players.isNotEmpty()) quantile(players.map { it.centerY }.sorted(), 0.5f) else null
        val playersWidth: Float? = if (players.size >= c.minPlayers) {
            ((quantile(xs, c.spreadHigh) - quantile(xs, c.spreadLow)) / c.spreadShareOfFrame)
                .coerceIn(c.minWidth, c.maxWidth)
        } else null

        val motionX = motion?.takeIf { it.totalEnergy >= c.motionMinEnergy }
            ?.let { MotionActivityAnalyzer.centroid(it) }

        // 1. Ball
        val ball = detections
            .filter { it.kind == DetectionKind.BALL && it.confidence >= c.ballMinConfidence && onCourt(it.centerY, c) }
            .maxByOrNull { it.confidence }
        if (ball != null) {
            lastBallX = ball.centerX; lastBallY = ball.centerY; lastBallAtMs = nowMs
        }

        val subjectX: Float
        val subjectY: Float
        val width: Float
        val source: FocusSource
        when {
            lastBallAtMs != Long.MIN_VALUE && nowMs - lastBallAtMs <= c.ballHoldMs -> {
                subjectX = lastBallX; subjectY = playersY ?: lastBallY
                width = playersWidth ?: c.minWidth
                source = FocusSource.BALL
            }
            playersWidth != null -> {
                val median = quantile(xs, 0.5f)
                subjectX = if (motionX != null) median * (1f - c.motionBlend) + motionX * c.motionBlend else median
                subjectY = playersY ?: 0.55f
                width = playersWidth
                source = FocusSource.PLAYERS
            }
            motionX != null && motion != null -> {
                subjectX = motionX; subjectY = 0.55f
                width = ((MotionActivityAnalyzer.spread(motion) ?: 0f) * 4f).coerceIn(c.minWidth, c.maxWidth)
                source = FocusSource.MOTION
            }
            else -> return null
        }

        updateLead(subjectX, source, width, nowMs, c)
        return FocusTarget((subjectX + lead).coerceIn(0f, 1f), subjectY, width, source)
    }

    /** Tracks the subject's horizontal speed and turns it into a smoothed look-ahead offset. */
    private fun updateLead(x: Float, source: FocusSource, width: Float, nowMs: Long, c: Config) {
        val px = prevX
        if (px == null || source != prevSource || nowMs - prevMs > 1_500 || nowMs <= prevMs) {
            // New subject or a gap: speed is unknown, so ease the lead out instead of guessing.
            if (px == null || source != prevSource) velocity = 0f
        } else {
            val dt = (nowMs - prevMs) / 1000f
            val instant = (x - px) / dt
            velocity += c.velocitySmoothing * (instant - velocity)
        }
        val cap = c.leadFraction * width
        val target = if (abs(velocity) >= c.minLeadSpeed) (velocity * c.leadTimeSec).coerceIn(-cap, cap) else 0f
        lead += c.leadSmoothing * (target - lead)
        prevX = x; prevMs = nowMs; prevSource = source
    }

    private fun onCourt(y: Float, c: Config): Boolean = y >= c.courtTop && y <= c.courtBottom

    private fun quantile(sorted: List<Float>, q: Float): Float {
        if (sorted.size == 1) return sorted[0]
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = (lo + 1).coerceAtMost(sorted.size - 1)
        val f = pos - lo
        return sorted[lo] * (1f - f) + sorted[hi] * f
    }
}

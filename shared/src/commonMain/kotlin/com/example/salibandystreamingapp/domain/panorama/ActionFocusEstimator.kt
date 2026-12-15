package com.example.salibandystreamingapp.domain.panorama

/**
 * Decides where the play is, in priority order:
 *  1. **Ball** — best ball detection on the court; held for [Config.ballHoldMs]
 *     after it was last seen (the ball is often hidden by sticks and legs).
 *  2. **Players** — median x of on-court people (feet inside the court band, so
 *     spectators and the bench above the boards are ignored), lightly blended
 *     with the motion centroid. Crop width follows the players' spread.
 *  3. **Motion** — centroid of [MotionProfile] when there's enough activity.
 *  4. Nothing → null (the controller holds its position).
 *
 * Not thread-safe; call from one coroutine.
 */
class ActionFocusEstimator(private val config: Config = Config()) {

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
        val ballWidth: Float = 0.40f,
        val minWidth: Float = 0.35f,
        val maxWidth: Float = 0.90f,
        /** Extra framing around the players' inter-quartile spread, each side. */
        val spreadMargin: Float = 0.12f,
    )

    private var lastBallX = 0f
    private var lastBallY = 0f
    private var lastBallAtMs = Long.MIN_VALUE

    fun reset() { lastBallAtMs = Long.MIN_VALUE }

    fun estimate(detections: List<Detection>, motion: MotionProfile?, nowMs: Long): FocusTarget? {
        // 1. Ball
        val ball = detections
            .filter { it.kind == DetectionKind.BALL && it.confidence >= config.ballMinConfidence && onCourt(it.centerY) }
            .maxByOrNull { it.confidence }
        if (ball != null) {
            lastBallX = ball.centerX; lastBallY = ball.centerY; lastBallAtMs = nowMs
        }
        if (lastBallAtMs != Long.MIN_VALUE && nowMs - lastBallAtMs <= config.ballHoldMs) {
            return FocusTarget(lastBallX, lastBallY, config.ballWidth, FocusSource.BALL)
        }

        val motionX = motion?.takeIf { it.totalEnergy >= config.motionMinEnergy }
            ?.let { MotionActivityAnalyzer.centroid(it) }

        // 2. Players
        val players = detections.filter {
            it.kind == DetectionKind.PERSON &&
                it.confidence >= config.personMinConfidence &&
                onCourt(it.centerY + it.height / 2f)
        }
        if (players.size >= config.minPlayers) {
            val xs = players.map { it.centerX }.sorted()
            val ys = players.map { it.centerY }.sorted()
            val median = quantile(xs, 0.5f)
            val x = if (motionX != null) median * (1f - config.motionBlend) + motionX * config.motionBlend else median
            val spread = quantile(xs, 0.75f) - quantile(xs, 0.25f)
            val width = (spread + 2f * config.spreadMargin).coerceIn(config.minWidth, config.maxWidth)
            return FocusTarget(x, quantile(ys, 0.5f), width, FocusSource.PLAYERS)
        }

        // 3. Motion
        if (motionX != null && motion != null) {
            val sd = MotionActivityAnalyzer.spread(motion) ?: 0f
            val width = (sd * 4f).coerceIn(config.minWidth, config.maxWidth)
            return FocusTarget(motionX, 0.55f, width, FocusSource.MOTION)
        }

        return null
    }

    private fun onCourt(y: Float): Boolean = y >= config.courtTop && y <= config.courtBottom

    private fun quantile(sorted: List<Float>, q: Float): Float {
        if (sorted.size == 1) return sorted[0]
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = (lo + 1).coerceAtMost(sorted.size - 1)
        val f = pos - lo
        return sorted[lo] * (1f - f) + sorted[hi] * f
    }
}

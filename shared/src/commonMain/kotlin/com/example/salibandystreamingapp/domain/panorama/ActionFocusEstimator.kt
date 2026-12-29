package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.exp

/** Horizontal extent of the playing floor in panorama coordinates (from [CourtModel]). */
data class CourtExtents(val left: Float, val right: Float)

/**
 * Decides where the play is and how wide to frame it.
 *
 * **Subject**, in priority order:
 *  1. **Ball**: the best ball detection on the court, held for [Config.ballHoldMs]
 *     after it was last seen.
 *  2. **Players**: the densest group of on-court players, NOT the average of everyone.
 *     Positions go into a short-memory "heat map" across the panorama
 *     ([Config.heatTauSec]), and the window of [Config.clusterWindow] width with the
 *     most players wins. The current group is kept unless another one is clearly
 *     bigger ([Config.clusterKeep]). Averaging everyone put the camera between two
 *     groups or at the wrong end (2026-12-19 game).
 *  3. **Motion**: the centroid of [MotionProfile] when there's enough activity.
 *  4. Nothing → null (the controller holds its position).
 *
 * The players/motion target is then smoothed over [Config.targetSmoothingSec].
 *
 * **Framing width**: zoomed out, wide enough for most players: the 10–90 % player
 * spread fills [Config.spreadShareOfFrame] of the frame, between minWidth and maxWidth.
 *
 * **Lead room**: the frame shifts ahead of the play, but only once play has moved
 * the same way for [Config.leadConsistencySec]. It eases in over
 * [Config.leadSmoothingSec], so small back-and-forth passing doesn't swing the picture.
 *
 * **Goal in view**: when the play is in a goal's third of the court, or attacking
 * towards a goal from that half, the frame is kept so that this goal (and its
 * keeper) stays inside the picture. This needs [CourtExtents].
 *
 * **With a [PlayContext]** (teams, direction of play, estimated possession) the
 * framing follows the team believed to have the ball instead of plain motion:
 *  - room ahead is given in that team's direction of play (for pass receivers);
 *  - while it builds up from its own half, its rearmost player (who usually has the
 *    ball, e.g. behind their own goal during a line change) is kept in the picture,
 *    even if that means leaving part of the group out;
 *  - in its attacking half, the goal it attacks (and the keeper) is kept in view,
 *    as long as the group stays in the picture.
 *
 * Tuned in a simulated game against the 2026-12-19 behaviour: about 8–9 direction
 * changes per minute instead of 43–73 (human operator: 7.5).
 *
 * Not thread-safe. Call [estimate] from one coroutine; [config] may be swapped from
 * another thread (reference assignment only).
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
        val motionMinEnergy: Float = 40f,
        /** Narrowest frame (fraction of panorama width). Bigger = less zoom. */
        val minWidth: Float = 0.50f,
        /** Widest frame the compositor can actually show (set from PanoramaGeometry.fitRect). */
        val maxWidth: Float = 1.0f,
        val spreadLow: Float = 0.10f,
        val spreadHigh: Float = 0.90f,
        /** Share of the frame width the players' 10–90 % spread should fill (operator footage: 44 %). */
        val spreadShareOfFrame: Float = 0.44f,
        /** Width of the window, as a fraction of the panorama, in which the densest player group is searched. */
        val clusterWindow: Float = 0.30f,
        val heatBins: Int = 64,
        /** Memory of the player heat map. */
        val heatTauSec: Float = 0.4f,
        /** Keep the current group while it has at least this share of the best group's weight. */
        val clusterKeep: Float = 0.7f,
        /** Smoothing of the players/motion target. */
        val targetSmoothingSec: Float = 0.4f,
        /** Max shift of the frame ahead of the play, as a fraction of frame width (0 = off). */
        val leadFraction: Float = 0.22f,
        val leadTimeSec: Float = 0.8f,
        /** Below this speed (panorama widths per second) there's no lead. */
        val minLeadSpeed: Float = 0.04f,
        /** Play must keep moving the same way this long before lead room is given. */
        val leadConsistencySec: Float = 0.5f,
        val velocitySmoothing: Float = 0.35f,
        val leadSmoothingSec: Float = 0.8f,
        /** Goal line distance from the court end, as a share of court length (3.5 m of 40 m ≈ 0.09). */
        val goalLineFraction: Float = 0.09f,
        /** Within this share of the court from an end, that goal is always kept in view. */
        val goalZoneFraction: Float = 0.30f,
        /** Within this share, the goal is kept in view while play attacks towards it. */
        val attackZoneFraction: Float = 0.50f,
        /** Room between the goal and the frame edge, as a fraction of frame width. */
        val goalMarginFraction: Float = 0.05f,
    )

    private var lastBallX = 0f
    private var lastBallY = 0f
    private var lastBallAtMs = Long.MIN_VALUE

    private var heat = FloatArray(0)
    private var heatAtMs = Long.MIN_VALUE
    private var groupCentre: Float? = null
    private var smoothX: Float? = null
    private var smoothAtMs = 0L
    private var smoothSource: FocusSource? = null

    private var prevX: Float? = null
    private var prevMs = 0L
    private var prevSource: FocusSource? = null
    private var velocity = 0f
    private var direction = 0
    private var directionSinceMs = 0L
    private var lead = 0f

    fun reset() {
        lastBallAtMs = Long.MIN_VALUE
        heat = FloatArray(0); heatAtMs = Long.MIN_VALUE; groupCentre = null
        smoothX = null; smoothSource = null
        prevX = null; prevSource = null
        velocity = 0f; direction = 0; lead = 0f
    }

    fun estimate(
        detections: List<Detection>,
        motion: MotionProfile?,
        nowMs: Long,
        court: CourtExtents? = null,
        play: PlayContext? = null,
    ): FocusTarget? {
        val c = config
        val maxW = c.maxWidth.coerceAtLeast(c.minWidth)

        val players = detections.filter {
            it.kind == DetectionKind.PERSON &&
                it.confidence >= c.personMinConfidence &&
                onCourt(it.centerY + it.height / 2f, c)
        }
        val xs = players.map { it.centerX }.sorted()
        val playersY: Float? = if (players.isNotEmpty()) quantile(players.map { it.centerY }.sorted(), 0.5f) else null
        val playersWidth: Float? = if (players.size >= c.minPlayers) {
            ((quantile(xs, c.spreadHigh) - quantile(xs, c.spreadLow)) / c.spreadShareOfFrame).coerceIn(c.minWidth, maxW)
        } else null
        val heatTotal = updateHeat(xs, nowMs, c)

        val motionX = motion?.takeIf { it.totalEnergy >= c.motionMinEnergy }
            ?.let { MotionActivityAnalyzer.centroid(it) }

        val ball = detections
            .filter { it.kind == DetectionKind.BALL && it.confidence >= c.ballMinConfidence && onCourt(it.centerY, c) }
            .maxByOrNull { it.confidence }
        if (ball != null) {
            lastBallX = ball.centerX; lastBallY = ball.centerY; lastBallAtMs = nowMs
        }

        var subjectX: Float
        val subjectY: Float
        val width: Float
        val source: FocusSource
        when {
            lastBallAtMs != Long.MIN_VALUE && nowMs - lastBallAtMs <= c.ballHoldMs -> {
                subjectX = lastBallX; subjectY = playersY ?: lastBallY
                width = playersWidth ?: c.minWidth
                source = FocusSource.BALL
            }
            heatTotal >= c.minPlayers && players.isNotEmpty() -> {
                subjectX = densestGroup(xs, c)
                subjectY = playersY ?: 0.55f
                width = playersWidth ?: c.minWidth
                source = FocusSource.PLAYERS
            }
            motionX != null && motion != null -> {
                subjectX = motionX; subjectY = 0.55f
                width = ((MotionActivityAnalyzer.spread(motion) ?: 0f) * 4f).coerceIn(c.minWidth, maxW)
                source = FocusSource.MOTION
            }
            else -> return null
        }

        // The ball position is precise; players/motion targets are noisy, so smooth them.
        if (source != FocusSource.BALL) subjectX = smooth(subjectX, source, nowMs, c) else smoothX = null

        val owner = play?.possession ?: -1
        val possessionDir = if (owner in 0..1 && court != null) play!!.attackDir[owner] else 0
        val possessionLead = if (possessionDir != 0) possessionDir * c.leadFraction * width * play!!.confidence.coerceIn(0f, 1f) else null
        updateLead(subjectX, source, width, nowMs, c, possessionLead)
        var x = subjectX + lead
        x = if (possessionDir != 0 && court != null) {
            frameForPossession(x, subjectX, width, court, possessionDir, players.filter { it.team == owner }.map { it.centerX }, c)
        } else if (court != null) {
            keepGoalInView(x, subjectX, width, court, nowMs, c)
        } else x
        return FocusTarget(x.coerceIn(0f, 1f), subjectY, width, source)
    }

    // ── players: heat map + densest group with hysteresis ────────────────────

    /** Decays and adds to the heat map; returns its total in "players". */
    private fun updateHeat(xs: List<Float>, nowMs: Long, c: Config): Float {
        val bins = c.heatBins.coerceAtLeast(8)
        if (heat.size != bins) { heat = FloatArray(bins); heatAtMs = Long.MIN_VALUE }
        if (heatAtMs != Long.MIN_VALUE && nowMs > heatAtMs) {
            val decay = exp(-((nowMs - heatAtMs) / 1000f) / c.heatTauSec)
            for (i in heat.indices) heat[i] *= decay
        }
        heatAtMs = nowMs
        for (x in xs) {
            val b = (x * bins).toInt().coerceIn(0, bins - 1)
            heat[b] += 1f
            if (b > 0) heat[b - 1] += 0.5f
            if (b < bins - 1) heat[b + 1] += 0.5f
        }
        return heat.sum() / 2f   // each player adds 1 + 2 × 0.5
    }

    /** Centre of the densest player window, keeping the current group unless another is clearly bigger. */
    private fun densestGroup(xs: List<Float>, c: Config): Float {
        val bins = heat.size
        val win = (c.clusterWindow * bins).toInt().coerceIn(1, bins)
        val prefix = FloatArray(bins + 1)
        for (i in 0 until bins) prefix[i + 1] = prefix[i] + heat[i]
        fun sumAt(start: Int) = prefix[start + win] - prefix[start]

        var best = 0
        for (s in 1..bins - win) if (sumAt(s) > sumAt(best)) best = s
        var chosen = best
        groupCentre?.let { prev ->
            val ps = (prev * bins - win / 2f).toInt().coerceIn(0, bins - win)
            if (sumAt(ps) >= c.clusterKeep * sumAt(best)) chosen = ps
        }

        val lo = chosen.toFloat() / bins
        val hi = (chosen + win).toFloat() / bins
        val inside = xs.filter { it in lo..hi }
        val centre = if (inside.isNotEmpty()) inside.average().toFloat() else {
            var w = 0f; var acc = 0f
            for (i in chosen until chosen + win) { w += heat[i]; acc += heat[i] * (i + 0.5f) / bins }
            if (w > 0f) acc / w else (lo + hi) / 2f
        }
        groupCentre = centre
        return centre
    }

    private fun smooth(x: Float, source: FocusSource, nowMs: Long, c: Config): Float {
        val prev = smoothX
        val result = if (prev == null || smoothSource != source || nowMs <= smoothAtMs) x else {
            val a = 1f - exp(-((nowMs - smoothAtMs) / 1000f) / c.targetSmoothingSec)
            prev + a * (x - prev)
        }
        smoothX = result; smoothAtMs = nowMs; smoothSource = source
        return result
    }

    // ── lead room ────────────────────────────────────────────────────────────

    private fun updateLead(x: Float, source: FocusSource, width: Float, nowMs: Long, c: Config, overrideTarget: Float? = null) {
        val px = prevX
        var dtSec = 0f
        if (px == null || source != prevSource) {
            velocity = 0f
            direction = 0
            directionSinceMs = nowMs
        } else if (nowMs > prevMs && nowMs - prevMs <= 1_500) {
            dtSec = (nowMs - prevMs) / 1000f
            velocity += c.velocitySmoothing * ((x - px) / dtSec - velocity)
        }
        val dir = if (abs(velocity) < c.minLeadSpeed) 0 else if (velocity > 0f) 1 else -1
        if (dir != direction) { direction = dir; directionSinceMs = nowMs }
        val cap = c.leadFraction * width
        val target = overrideTarget?.coerceIn(-cap, cap)
            ?: if (isAttacking(nowMs, c)) (velocity * c.leadTimeSec).coerceIn(-cap, cap) else 0f
        if (dtSec > 0f) lead += (1f - exp(-dtSec / c.leadSmoothingSec)) * (target - lead)
        prevX = x; prevMs = nowMs; prevSource = source
    }

    /** True once play has moved the same way for [Config.leadConsistencySec]. */
    private fun isAttacking(nowMs: Long, c: Config): Boolean =
        direction != 0 && (nowMs - directionSinceMs) / 1000f >= c.leadConsistencySec

    // ── goal in view ─────────────────────────────────────────────────────────

    private fun keepGoalInView(x: Float, subjectX: Float, width: Float, court: CourtExtents, nowMs: Long, c: Config): Float {
        val len = court.right - court.left
        if (len < 0.2f) return x
        val attacking = isAttacking(nowMs, c)
        val towardLeft = subjectX < court.left + c.goalZoneFraction * len ||
            (subjectX < court.left + c.attackZoneFraction * len && attacking && direction < 0)
        val towardRight = subjectX > court.right - c.goalZoneFraction * len ||
            (subjectX > court.right - c.attackZoneFraction * len && attacking && direction > 0)
        val margin = c.goalMarginFraction * width
        return when {
            towardLeft && !towardRight -> minOf(x, court.left + c.goalLineFraction * len + width / 2f - margin)
            towardRight && !towardLeft -> maxOf(x, court.right - c.goalLineFraction * len - width / 2f + margin)
            else -> x
        }
    }

    /**
     * Framing when we believe [dir]-attacking team (players at [teamXs]) has the ball.
     * Build-up (play in its own half): keep its rearmost player in view, carrier first.
     * Attack (play in its attacking half): keep the attacked goal in view, group first.
     */
    private fun frameForPossession(
        x: Float, subjectX: Float, width: Float, court: CourtExtents, dir: Int, teamXs: List<Float>, c: Config,
    ): Float {
        val mid = (court.left + court.right) / 2f
        val len = court.right - court.left
        val margin = c.goalMarginFraction * width
        val half = width / 2f - margin
        val inOwnHalf = (subjectX - mid) * dir < 0f
        return if (inOwnHalf) {
            var out = x.coerceIn(subjectX - half, subjectX + half)
            if (teamXs.isNotEmpty()) {
                val rear = if (dir > 0) teamXs.min() else teamXs.max()
                out = if (dir > 0) minOf(out, rear + half) else maxOf(out, rear - half)
            }
            out
        } else {
            val goal = if (dir > 0) court.right - c.goalLineFraction * len else court.left + c.goalLineFraction * len
            val withGoal = if (dir > 0) maxOf(x, goal - half) else minOf(x, goal + half)
            withGoal.coerceIn(subjectX - half, subjectX + half)
        }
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

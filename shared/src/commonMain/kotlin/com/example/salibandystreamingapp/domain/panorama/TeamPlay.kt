package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * What the AI believes about the game state, used for framing.
 *
 * @property attackDir for team 0 and team 1: +1 = attacks towards the right end of the panorama, −1 = left.
 * @property possession team believed to have the ball (0/1), or −1 when unsure.
 * @property confidence 0..1 for [possession].
 */
data class PlayContext(val attackDir: IntArray, val possession: Int, val confidence: Float) {
    override fun equals(other: Any?): Boolean =
        other is PlayContext && attackDir.contentEquals(other.attackDir) &&
            possession == other.possession && confidence == other.confidence
    override fun hashCode(): Int = (attackDir.contentHashCode() * 31 + possession) * 31 + confidence.hashCode()
}

/**
 * Splits players into two teams by jersey colour.
 *
 * For every person detection, the torso area (upper middle of its box) is sampled
 * from the panorama, ignoring floor-coloured pixels, and turned into a colour feature
 * (brightness + two colour-opponent channels). Recent samples are clustered into
 * THREE groups: the two biggest are the teams; referees and goalies in other colours
 * end up in the small third group instead of pulling a team's colour towards them.
 * Team 0/1 keep their meaning over time (new centres are matched to the previous
 * ones). A player whose nearest group isn't a team, or who is far from both team
 * colours, is team −1.
 */
class TeamColourClassifier(
    private val maxSamples: Int = 400,
    /** Minimum distance between the two team colours (feature units) to trust the split. */
    private val minSeparation: Float = 0.12f,
    /** Each team must hold at least this share of the samples. */
    private val minTeamShare: Float = 0.2f,
) {
    private val samples = ArrayDeque<FloatArray>()
    private val sampleRgb = ArrayDeque<FloatArray>()
    private var centres: Array<FloatArray>? = null      // 3 k-means centres
    private var teamCentre: Array<FloatArray>? = null   // [team0, team1] feature centres
    private var teamRgb = arrayOf(FloatArray(3), FloatArray(3))
    private var otherCentre: FloatArray? = null

    val isReady: Boolean get() = teamCentre != null

    /** Average jersey colours (0xRRGGBB) of team 0 and team 1, for the operator panel. */
    fun teamColours(): Pair<Int, Int>? = if (!isReady) null else pack(teamRgb[0]) to pack(teamRgb[1])

    fun reset() { samples.clear(); sampleRgb.clear(); centres = null; teamCentre = null; otherCentre = null }

    fun classify(frame: AnalysisFrame, detections: List<Detection>, floorRgb: Int?): List<Detection> {
        val feats = detections.map { if (it.kind == DetectionKind.PERSON) torso(frame, it, floorRgb) else null }
        for (f in feats) if (f != null) {
            samples.addLast(f.first); sampleRgb.addLast(f.second)
            if (samples.size > maxSamples) { samples.removeFirst(); sampleRgb.removeFirst() }
        }
        recluster()
        return detections.mapIndexed { i, d ->
            val f = feats[i]
            if (f == null) d.copy(team = -1) else d.copy(team = assign(f.first))
        }
    }

    /** Team (0/1) for a colour feature, or −1 for referee/goalie colours or anything far from both teams. */
    internal fun assign(f: FloatArray): Int {
        val t = teamCentre ?: return -1
        val d0 = dist(f, t[0]); val d1 = dist(f, t[1])
        val other = otherCentre
        if (other != null && dist(f, other) < minOf(d0, d1)) return -1
        if (minOf(d0, d1) > 0.5f * dist(t[0], t[1])) return -1
        return if (d0 <= d1) 0 else 1
    }

    // ── internals ───────────────────────────────────────────────────────────

    /** (feature, mean RGB 0..1) of the torso area, or null if too few non-floor pixels. */
    private fun torso(frame: AnalysisFrame, d: Detection, floorRgb: Int?): Pair<FloatArray, FloatArray>? {
        val w = frame.width; val h = frame.height
        val top = d.centerY - d.height / 2f
        val x0 = ((d.centerX - d.width * 0.3f) * w).toInt().coerceIn(0, w - 1)
        val x1 = ((d.centerX + d.width * 0.3f) * w).toInt().coerceIn(0, w - 1)
        val y0 = ((top + d.height * 0.15f) * h).toInt().coerceIn(0, h - 1)
        val y1 = ((top + d.height * 0.45f) * h).toInt().coerceIn(0, h - 1)
        val fr = floorRgb?.let { (it shr 16) and 0xFF } ?: -1000
        val fg = floorRgb?.let { (it shr 8) and 0xFF } ?: -1000
        val fb = floorRgb?.let { it and 0xFF } ?: -1000
        var sr = 0; var sg = 0; var sb = 0; var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val o = (y * w + x) * 4
            val r = frame.rgba[o].toInt() and 0xFF
            val g = frame.rgba[o + 1].toInt() and 0xFF
            val b = frame.rgba[o + 2].toInt() and 0xFF
            if (abs(r - fr) + abs(g - fg) + abs(b - fb) < 60) continue   // floor showing through
            sr += r; sg += g; sb += b; n++
        }
        if (n < 6) return null
        val r = sr / (255f * n); val g = sg / (255f * n); val b = sb / (255f * n)
        return floatArrayOf((r + g + b) / 3f, r - g, (r + g - 2f * b) / 2f) to floatArrayOf(r, g, b)
    }

    private fun recluster() {
        if (samples.size < 30) return
        var c = centres ?: initCentres() ?: return
        val k = c.size
        val counts = IntArray(k)
        val rgbSums = Array(k) { FloatArray(3) }
        repeat(4) {
            val sums = Array(k) { FloatArray(3) }
            counts.fill(0); rgbSums.forEach { it.fill(0f) }
            samples.forEachIndexed { i, s ->
                var best = 0
                for (j in 1 until k) if (dist(s, c[j]) < dist(s, c[best])) best = j
                counts[best]++
                for (q in 0..2) { sums[best][q] += s[q]; rgbSums[best][q] += sampleRgb[i][q] }
            }
            c = Array(k) { j -> if (counts[j] > 0) FloatArray(3) { sums[j][it] / counts[j] } else c[j] }
        }
        centres = c
        // The two biggest groups are the teams; the third is referees/goalies.
        val order = (0 until k).sortedByDescending { counts[it] }
        val a = order[0]; val b = order[1]
        val n = samples.size.toFloat()
        if (counts[b] / n < minTeamShare || dist(c[a], c[b]) < minSeparation) {
            teamCentre = null; otherCentre = null
            if (counts[b] == 0) centres = null   // degenerate (everyone the same colour): start over next time
            return
        }
        val prev = teamCentre
        val swap = prev != null && dist(c[a], prev[1]) + dist(c[b], prev[0]) < dist(c[a], prev[0]) + dist(c[b], prev[1])
        val t0 = if (swap) b else a
        val t1 = if (swap) a else b
        teamCentre = arrayOf(c[t0].copyOf(), c[t1].copyOf())
        teamRgb = arrayOf(FloatArray(3) { rgbSums[t0][it] / counts[t0] }, FloatArray(3) { rgbSums[t1][it] / counts[t1] })
        val o = order[2]
        otherCentre = if (k > 2 && counts[o] > 0) c[o].copyOf() else null
    }

    /** Farthest-point start: the sample farthest from the mean, then repeatedly the one farthest from those chosen. */
    private fun initCentres(): Array<FloatArray>? {
        val mean = FloatArray(3)
        for (s in samples) for (q in 0..2) mean[q] += s[q] / samples.size
        val chosen = ArrayList<FloatArray>()
        chosen += samples.maxByOrNull { dist(it, mean) } ?: return null
        while (chosen.size < 3) {
            chosen += samples.maxByOrNull { s -> chosen.minOf { dist(s, it) } } ?: return null
        }
        return chosen.map { it.copyOf() }.toTypedArray()
    }

    private fun dist(a: FloatArray, b: FloatArray): Float {
        val d0 = a[0] - b[0]; val d1 = a[1] - b[1]; val d2 = a[2] - b[2]
        return sqrt(d0 * d0 + d1 * d1 + d2 * d2)
    }

    private fun pack(rgb: FloatArray): Int =
        ((rgb[0] * 255).toInt().coerceIn(0, 255) shl 16) or ((rgb[1] * 255).toInt().coerceIn(0, 255) shl 8) or
            (rgb[2] * 255).toInt().coerceIn(0, 255)
}

/**
 * Works out which way each team plays and which team probably has the ball.
 *
 * **Direction of play**: at a face-off each team stands in its own half and plays
 * towards the opposite goal. Over a ~2 s window, when ≥ 85 % of team players are on
 * "their" side (team 0 one half, team 1 the other), team 0 attacks away from its half.
 * Teams change ends between periods, and the next line-up updates this.
 *
 * **Possession (estimate)**: mostly *momentum*. When play moves, the team running
 * towards the goal it attacks is the one with the ball (on a breakaway both teams run
 * the same way, but only one runs towards its own target). A smaller *territory* term
 * favours the team whose attacking half the play is in. The estimate must hold for
 * 0.8 s before it switches. It's a heuristic: without seeing the ball it can be wrong,
 * which is why framing still keeps the whole group in view.
 */
class PlayDirectionTracker(
    private val windowSec: Float = 2f,
    private val separation: Float = 0.85f,
    /** Average team players per frame needed (per team) to judge a line-up. */
    private val minPerTeam: Float = 2f,
) {
    private val side = FloatArray(4)     // decayed counts: team0 left, team0 right, team1 left, team1 right
    private var frames = 0f
    private var lastMs = Long.MIN_VALUE
    var attackDir: IntArray? = null
        private set

    private val meanX = arrayOfNulls<Float>(2)
    private val velocity = FloatArray(2)
    private var possession = -1
    private var candidate = -1
    private var candidateSinceMs = 0L
    private var confidence = 0f

    fun reset() {
        side.fill(0f); frames = 0f; lastMs = Long.MIN_VALUE; attackDir = null
        meanX.fill(null); velocity.fill(0f); possession = -1; candidate = -1; confidence = 0f
    }

    fun update(detections: List<Detection>, court: CourtExtents?, nowMs: Long): PlayContext? {
        if (court == null) return null
        val mid = (court.left + court.right) / 2f
        val half = (court.right - court.left) / 2f
        val dtSec = if (lastMs == Long.MIN_VALUE || nowMs <= lastMs) 0f else (nowMs - lastMs) / 1000f
        lastMs = nowMs

        // ── line-up → direction of play ──
        val decay = if (dtSec > 0f) exp(-dtSec / windowSec) else 1f
        for (i in side.indices) side[i] *= decay
        frames = frames * decay + 1f
        val teamXs = arrayOf(ArrayList<Float>(), ArrayList<Float>())
        for (d in detections) if (d.kind == DetectionKind.PERSON && d.team in 0..1) {
            teamXs[d.team] += d.centerX
            side[d.team * 2 + if (d.centerX < mid) 0 else 1] += 1f
        }
        val t0 = side[0] + side[1]; val t1 = side[2] + side[3]
        if (t0 / frames >= minPerTeam && t1 / frames >= minPerTeam) {
            val total = t0 + t1
            when {
                (side[0] + side[3]) / total >= separation -> attackDir = intArrayOf(1, -1)
                (side[1] + side[2]) / total >= separation -> attackDir = intArrayOf(-1, 1)
            }
        }
        val dirs = attackDir ?: return null

        // ── possession estimate ──
        val scores = FloatArray(2)
        var bothSeen = true
        for (t in 0..1) {
            val xs = teamXs[t]
            if (xs.isEmpty()) { bothSeen = false; continue }
            val m = xs.average().toFloat()
            val prev = meanX[t]
            val smoothed = if (prev == null || dtSec <= 0f) m else prev + (1f - exp(-dtSec / 0.5f)) * (m - prev)
            if (prev != null && dtSec > 0f) velocity[t] += 0.3f * ((smoothed - prev) / dtSec - velocity[t])
            meanX[t] = smoothed
            val momentum = velocity[t] * dirs[t]
            val territory = ((smoothed - mid) / half).coerceIn(-1f, 1f) * dirs[t]
            scores[t] = 0.7f * tanh(momentum / 0.06f) + 0.3f * territory
        }
        if (bothSeen) {
            val diff = scores[0] - scores[1]
            val c = when { diff > 0.2f -> 0; diff < -0.2f -> 1; else -> -1 }
            if (c != candidate) { candidate = c; candidateSinceMs = nowMs }
            if (c != -1 && c != possession && nowMs - candidateSinceMs >= 800) possession = c
            confidence = if (possession == -1) 0f else (abs(diff) / 0.6f).coerceIn(0f, 1f)
        }
        return PlayContext(dirs.copyOf(), possession, confidence)
    }
}

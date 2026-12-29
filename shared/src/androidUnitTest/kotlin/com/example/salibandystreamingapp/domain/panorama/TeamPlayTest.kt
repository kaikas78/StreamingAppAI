package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TeamPlayTest {

    // ── jersey colours ──────────────────────────────────────────────────────

    private val w = 400
    private val h = 200
    private val floor = intArrayOf(170, 200, 230)

    /** Floor-coloured frame with "players": a jersey-coloured torso above dark shorts. */
    private fun frameWith(players: List<Pair<Float, IntArray>>): Pair<AnalysisFrame, List<Detection>> {
        val px = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            px[i * 4] = floor[0].toByte(); px[i * 4 + 1] = floor[1].toByte(); px[i * 4 + 2] = floor[2].toByte()
            px[i * 4 + 3] = 255.toByte()
        }
        val dets = players.map { (x, jersey) ->
            val cx = (x * w).toInt(); val top = 80; val ph = 40; val pw = 12
            for (y in top until top + ph) for (xx in cx - pw / 2 until cx + pw / 2) {
                val col = if (y < top + ph / 2) jersey else intArrayOf(20, 20, 20)
                val o = (y * w + xx) * 4
                px[o] = col[0].toByte(); px[o + 1] = col[1].toByte(); px[o + 2] = col[2].toByte()
            }
            Detection(DetectionKind.PERSON, 0.6f, x, (top + ph / 2f) / h, pw.toFloat() / w, ph.toFloat() / h)
        }
        return AnalysisFrame(w, h, px, 0) to dets
    }

    private val dark = intArrayOf(25, 25, 30)
    private val white = intArrayOf(235, 235, 235)
    private val referee = intArrayOf(230, 40, 40)

    @Test
    fun `splits players into two teams by jersey colour and leaves the referee out`() {
        val clf = TeamColourClassifier()
        val floorRgb = (floor[0] shl 16) or (floor[1] shl 8) or floor[2]
        val layout = listOf(0.1f to dark, 0.2f to dark, 0.3f to dark, 0.6f to white, 0.7f to white, 0.8f to white, 0.45f to referee)
        var result: List<Detection> = emptyList()
        repeat(8) { val (f, d) = frameWith(layout); result = clf.classify(f, d, floorRgb) }
        assertTrue(clf.isReady)
        val teams = result.map { it.team }
        assertEquals(1, teams.subList(0, 3).distinct().size)
        assertEquals(1, teams.subList(3, 6).distinct().size)
        assertNotEquals(teams[0], teams[3])
        assertTrue(teams[0] in 0..1 && teams[3] in 0..1)
        assertEquals(-1, teams[6], "referee should be unknown")
    }

    @Test
    fun `not ready while everyone wears the same colour`() {
        val clf = TeamColourClassifier()
        repeat(8) { val (f, d) = frameWith(List(6) { (0.1f + it * 0.12f) to dark }); clf.classify(f, d, null) }
        assertTrue(!clf.isReady)
    }

    // ── direction of play and possession ────────────────────────────────────

    private val court = CourtExtents(0.05f, 0.95f)
    private fun p(x: Float, team: Int) = Detection(DetectionKind.PERSON, 0.6f, x, 0.6f, 0.02f, 0.1f, team)

    @Test
    fun `line-up at a face-off sets the direction of play`() {
        val t = PlayDirectionTracker()
        val lineUp = listOf(0.25f, 0.3f, 0.35f, 0.4f).map { p(it, 0) } + listOf(0.6f, 0.65f, 0.7f, 0.75f).map { p(it, 1) }
        var ctx: PlayContext? = null
        for (i in 0 until 45) ctx = t.update(lineUp, court, i * 66L)
        assertNotNull(ctx)
        assertArrayEquals(intArrayOf(1, -1), ctx!!.attackDir)   // team 0 starts on the left → attacks right
    }

    @Test
    fun `next line-up with swapped ends updates the direction`() {
        val t = PlayDirectionTracker()
        val first = listOf(0.25f, 0.3f, 0.35f).map { p(it, 0) } + listOf(0.65f, 0.7f, 0.75f).map { p(it, 1) }
        val swapped = listOf(0.65f, 0.7f, 0.75f).map { p(it, 0) } + listOf(0.25f, 0.3f, 0.35f).map { p(it, 1) }
        for (i in 0 until 45) t.update(first, court, i * 66L)
        var ctx: PlayContext? = null
        for (i in 45 until 150) ctx = t.update(swapped, court, i * 66L)
        assertArrayEquals(intArrayOf(-1, 1), ctx!!.attackDir)
    }

    @Test
    fun `mixed play does not change the direction`() {
        val t = PlayDirectionTracker()
        val lineUp = listOf(0.25f, 0.3f, 0.35f).map { p(it, 0) } + listOf(0.65f, 0.7f, 0.75f).map { p(it, 1) }
        val mixed = listOf(0.5f, 0.55f, 0.6f).map { p(it, 0) } + listOf(0.52f, 0.58f, 0.62f).map { p(it, 1) }
        for (i in 0 until 45) t.update(lineUp, court, i * 66L)
        var ctx: PlayContext? = null
        for (i in 45 until 300) ctx = t.update(mixed, court, i * 66L)
        assertArrayEquals(intArrayOf(1, -1), ctx!!.attackDir)
    }

    @Test
    fun `team running towards its attacking goal is judged to have the ball`() {
        val t = PlayDirectionTracker()
        val lineUp = listOf(0.25f, 0.3f, 0.35f).map { p(it, 0) } + listOf(0.65f, 0.7f, 0.75f).map { p(it, 1) }
        for (i in 0 until 45) t.update(lineUp, court, i * 66L)
        // Breakaway to the LEFT: everyone runs left; team 1 attacks left → team 1 has the ball.
        var ctx: PlayContext? = null
        var x = 0.6f
        for (i in 45 until 90) {
            ctx = t.update(listOf(p(x, 1), p(x + 0.02f, 1), p(x + 0.06f, 0), p(x + 0.08f, 0)), court, i * 66L)
            x -= 0.006f
        }
        assertEquals(1, ctx!!.possession)
        assertTrue(ctx.confidence > 0.3f)
    }

    @Test
    fun `no direction without the court`() {
        assertNull(PlayDirectionTracker().update(listOf(p(0.3f, 0), p(0.7f, 1)), null, 0))
    }

    // ── framing with possession ─────────────────────────────────────────────

    @Test
    fun `build-up from own end keeps the rearmost player of the team with the ball in view`() {
        val e = ActionFocusEstimator()
        val play = PlayContext(intArrayOf(1, -1), possession = 0, confidence = 1f)
        // Team 0 (attacks right) has a defender behind its own goal at 0.12; the crowd is around 0.40.
        val dets = listOf(p(0.12f, 0), p(0.36f, 0), p(0.40f, 0), p(0.38f, 1), p(0.42f, 1), p(0.44f, 1))
        var t: FocusTarget? = null
        for (i in 0 until 30) t = e.estimate(dets, null, i * 66L, court, play)
        val half = t!!.widthFraction / 2f - 0.05f * t.widthFraction
        assertTrue(t.x - half <= 0.12f + 1e-4f, "rear player out of frame: centre ${t.x}, width ${t.widthFraction}")
    }

    @Test
    fun `in the attacking half the attacked goal is kept in view`() {
        val e = ActionFocusEstimator()
        val play = PlayContext(intArrayOf(1, -1), possession = 0, confidence = 1f)
        val dets = listOf(p(0.63f, 0), p(0.65f, 0), p(0.67f, 1), p(0.66f, 1))
        var t: FocusTarget? = null
        for (i in 0 until 30) t = e.estimate(dets, null, i * 66L, court, play)
        val half = t!!.widthFraction / 2f - 0.05f * t.widthFraction
        val goal = 0.95f - 0.09f * 0.9f
        assertTrue(t.x + half >= goal - 1e-4f, "goal out of frame: centre ${t.x}")
        assertTrue(t.x - half <= 0.63f, "group out of frame")
    }

    @Test
    fun `room ahead follows the direction of the team with the ball`() {
        val e = ActionFocusEstimator()
        val play = PlayContext(intArrayOf(1, -1), possession = 1, confidence = 1f)   // team 1 attacks left
        val dets = listOf(p(0.48f, 1), p(0.50f, 1), p(0.52f, 0))
        var t: FocusTarget? = null
        for (i in 0 until 45) t = e.estimate(dets, null, i * 66L, court, play)
        assertTrue(t!!.x < 0.50f - 0.05f, "no room ahead to the left: ${t.x}")
    }
}

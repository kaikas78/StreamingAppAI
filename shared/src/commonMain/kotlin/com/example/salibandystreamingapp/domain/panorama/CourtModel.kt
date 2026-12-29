package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs

/**
 * Learns where the playing floor is in the panorama from its colour, so that
 * following ignores the stands, the benches and the walls.
 *
 * Each update:
 *  1. reference floor colour = per-channel median of the lower-middle part of the
 *     panorama (rows 55–90 %, columns 25–75 %), which is floor in a normal setup;
 *  2. for every grid cell, the share of its pixels close to that colour feeds a slow
 *     running average (players moving over the floor don't erase it);
 *  3. the floor = cells above 50 % that are connected to that lower-middle seed area.
 *     A blue wall above the boards is not connected (the board/advert band is between),
 *     so it isn't mistaken for floor even if its colour is similar.
 *
 * From the floor mask it gives the court's horizontal extent ([extents]) and, per
 * column, its top and bottom rows ([isOnCourt] for a player's feet).
 */
class CourtModel(
    private val cols: Int = 96,
    private val rows: Int = 36,
    /** Max L1 RGB distance (0..765) from the reference colour that still counts as floor. */
    private val colourTolerance: Int = 70,
) {
    private val prob = FloatArray(cols * rows)
    private val floor = BooleanArray(cols * rows)
    private val topRow = IntArray(cols) { -1 }
    private val bottomRow = IntArray(cols) { -1 }
    private var updates = 0
    private var cachedExtents: CourtExtents? = null

    val isReady: Boolean get() = updates >= WARMUP_UPDATES && cachedExtents != null

    fun extents(): CourtExtents? = if (isReady) cachedExtents else null

    /** Latest reference floor colour as 0xRRGGBB, or null before the first update. */
    var floorColour: Int? = null
        private set

    /** Is a point at ([x], [y]) (panorama 0..1, top-left origin) on the floor area, with one cell of slack? */
    fun isOnCourt(x: Float, y: Float): Boolean {
        if (!isReady) return y in 0.15f..0.99f
        val c = (x * cols).toInt().coerceIn(0, cols - 1)
        val r = (y * rows).toInt().coerceIn(0, rows - 1)
        for (cc in maxOf(0, c - 1)..minOf(cols - 1, c + 1)) {
            if (topRow[cc] >= 0 && r >= topRow[cc] - 1 && r <= bottomRow[cc] + 1) return true
        }
        return false
    }

    fun reset() {
        prob.fill(0f); floor.fill(false); topRow.fill(-1); bottomRow.fill(-1)
        updates = 0; cachedExtents = null
    }

    fun update(frame: AnalysisFrame) {
        val w = frame.width; val h = frame.height
        if (w < cols || h < rows) return
        val px = frame.rgba
        val (rr, gg, bb) = referenceColour(frame)
        floorColour = (rr shl 16) or (gg shl 8) or bb

        val alpha = if (updates < WARMUP_UPDATES) 0.3f else 0.05f
        for (gr in 0 until rows) for (gc in 0 until cols) {
            val y0 = gr * h / rows; val y1 = (gr + 1) * h / rows
            val x0 = gc * w / cols; val x1 = (gc + 1) * w / cols
            var hit = 0; var n = 0
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val o = (y * w + x) * 4
                    val d = abs((px[o].toInt() and 0xFF) - rr) + abs((px[o + 1].toInt() and 0xFF) - gg) +
                        abs((px[o + 2].toInt() and 0xFF) - bb)
                    if (d <= colourTolerance) hit++
                    n++
                    x += 3
                }
                y += 3
            }
            val i = gr * cols + gc
            val share = if (n > 0) hit.toFloat() / n else 0f
            prob[i] += alpha * (share - prob[i])
        }
        updates++
        rebuildMask()
    }

    // ── internals ───────────────────────────────────────────────────────────

    private fun referenceColour(frame: AnalysisFrame): Triple<Int, Int, Int> {
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        val w = frame.width; val h = frame.height; val px = frame.rgba
        var n = 0
        var y = (h * 0.55f).toInt()
        while (y < (h * 0.90f).toInt()) {
            var x = (w * 0.25f).toInt()
            while (x < (w * 0.75f).toInt()) {
                val o = (y * w + x) * 4
                hr[px[o].toInt() and 0xFF]++; hg[px[o + 1].toInt() and 0xFF]++; hb[px[o + 2].toInt() and 0xFF]++
                n++
                x += 4
            }
            y += 4
        }
        return Triple(median(hr, n), median(hg, n), median(hb, n))
    }

    private fun median(hist: IntArray, n: Int): Int {
        var acc = 0
        for (v in 0 until 256) { acc += hist[v]; if (acc * 2 >= n) return v }
        return 255
    }

    private fun rebuildMask() {
        floor.fill(false)
        val stack = ArrayDeque<Int>()
        val r0 = (rows * 0.60f).toInt(); val r1 = (rows * 0.85f).toInt()
        val c0 = (cols * 0.30f).toInt(); val c1 = (cols * 0.70f).toInt()
        for (r in r0..r1) for (c in c0..c1) {
            val i = r * cols + c
            if (prob[i] > 0.5f && !floor[i]) { floor[i] = true; stack.addLast(i) }
        }
        while (stack.isNotEmpty()) {
            val i = stack.removeLast()
            val r = i / cols; val c = i % cols
            fun visit(j: Int) { if (!floor[j] && prob[j] > 0.5f) { floor[j] = true; stack.addLast(j) } }
            if (r > 0) visit(i - cols)
            if (r < rows - 1) visit(i + cols)
            if (c > 0) visit(i - 1)
            if (c < cols - 1) visit(i + 1)
        }
        var left = -1; var right = -1
        for (c in 0 until cols) {
            var top = -1; var bottom = -1; var count = 0
            for (r in 0 until rows) if (floor[r * cols + c]) {
                if (top < 0) top = r
                bottom = r; count++
            }
            if (count >= 3) {
                topRow[c] = top; bottomRow[c] = bottom
                if (left < 0) left = c
                right = c
            } else {
                topRow[c] = -1; bottomRow[c] = -1
            }
        }
        cachedExtents = if (left >= 0 && right - left >= cols / 5)
            CourtExtents(left.toFloat() / cols, (right + 1).toFloat() / cols) else null
    }

    private companion object {
        const val WARMUP_UPDATES = 10
    }
}

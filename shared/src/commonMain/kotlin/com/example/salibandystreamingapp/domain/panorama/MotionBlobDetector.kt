package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Finds moving people without an AI model: frame differencing on a grid of
 * [cellPx]-pixel cells, then connected moving areas ("blobs") become person
 * [Detection]s.
 *
 * Each blob counts as one player whatever its size. The older pixel-sum approach
 * let players close to the camera, who look big, outweigh the whole far side.
 * A big blob (several players running together) counts as up to three. The moving
 * cells are grown by one cell before grouping, so one player whose shirt and shorts
 * happen to leave gaps isn't split into several "players". Blobs whose
 * lowest point (the feet) isn't on the court ([CourtModel.isOnCourt]) are dropped:
 * spectators, benches, people walking behind the boards.
 */
class MotionBlobDetector(
    private val cellPx: Int = 8,
    /** Per-cell mean luma change (0..255) that counts as movement. */
    private val threshold: Float = 10f,
    private val minCells: Int = 2,
    /** Blob size (cells) counted as one player; bigger blobs count as up to 3. */
    private val cellsPerPlayer: Int = 8,
) {
    private var prev: FloatArray? = null
    private var gw = 0
    private var gh = 0

    fun reset() { prev = null }

    fun detect(frame: AnalysisFrame, court: CourtModel?): List<Detection> {
        val w = frame.width / cellPx
        val h = frame.height / cellPx
        if (w < 4 || h < 4) return emptyList()
        val cur = lumaGrid(frame, w, h)
        val p = prev
        val sizeChanged = w != gw || h != gh
        prev = cur; gw = w; gh = h
        if (p == null || sizeChanged) return emptyList()

        val moving = BooleanArray(w * h) { abs(cur[it] - p[it]) > threshold }
        // Grow by one cell (8-neighbourhood) so the parts of one player join up.
        val grown = BooleanArray(w * h)
        for (r in 0 until h) for (c in 0 until w) {
            if (!moving[r * w + c]) continue
            for (rr in maxOf(0, r - 1)..minOf(h - 1, r + 1)) for (cc in maxOf(0, c - 1)..minOf(w - 1, c + 1)) {
                grown[rr * w + cc] = true
            }
        }
        val seen = BooleanArray(w * h)
        val out = ArrayList<Detection>()
        val stack = ArrayDeque<Int>()
        for (start in grown.indices) {
            if (!grown[start] || seen[start]) continue
            var count = 0; var sumC = 0L
            var minC = w; var maxC = -1; var minR = h; var maxR = -1
            seen[start] = true; stack.addLast(start)
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                val r = i / w; val c = i % w
                if (moving[i]) {   // stats from the real moving cells, not the grown halo
                    count++; sumC += c
                    if (c < minC) minC = c
                    if (c > maxC) maxC = c
                    if (r < minR) minR = r
                    if (r > maxR) maxR = r
                }
                fun visit(j: Int) { if (grown[j] && !seen[j]) { seen[j] = true; stack.addLast(j) } }
                if (r > 0) visit(i - w)
                if (r < h - 1) visit(i + w)
                if (c > 0) visit(i - 1)
                if (c < w - 1) visit(i + 1)
            }
            if (count < minCells) continue
            val cx = (sumC.toFloat() / count + 0.5f) / w
            val top = minR.toFloat() / h
            val bottom = (maxR + 1).toFloat() / h
            if (court != null && !court.isOnCourt(cx, bottom)) continue
            if (court == null && bottom !in 0.15f..0.99f) continue
            val det = Detection(
                kind = DetectionKind.PERSON,
                confidence = 0.6f,
                centerX = cx,
                centerY = (top + bottom) / 2f,
                width = (maxC - minC + 1).toFloat() / w,
                height = bottom - top,
            )
            val copies = sqrt(count.toFloat() / cellsPerPlayer).roundToInt().coerceIn(1, 3)
            repeat(copies) { out += det }
        }
        return out
    }

    private fun lumaGrid(frame: AnalysisFrame, w: Int, h: Int): FloatArray {
        val g = FloatArray(w * h)
        val px = frame.rgba
        val fw = frame.width
        for (r in 0 until h) for (c in 0 until w) {
            var sum = 0; var n = 0
            var y = r * cellPx
            while (y < (r + 1) * cellPx) {
                var x = c * cellPx
                while (x < (c + 1) * cellPx) {
                    val o = (y * fw + x) * 4
                    sum += ((px[o].toInt() and 0xFF) * 77 + (px[o + 1].toInt() and 0xFF) * 150 +
                        (px[o + 2].toInt() and 0xFF) * 29) shr 8
                    n++
                    x += 2
                }
                y += 2
            }
            g[r * w + c] = sum.toFloat() / n
        }
        return g
    }
}

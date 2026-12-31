package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Finds the floorball rink automatically in a panorama snapshot.
 *
 * The rink is a 40 × 20 m rectangle with rounded corners, enclosed by white boards.
 *  1. Candidate floor colours: the most common colours in the lower part of the picture
 *     (ignoring black = uncovered and white = boards). Trying several handles both a
 *     court laid on a differently coloured hall floor and one on the same floor.
 *  2. For each colour, the floor mask (with thin painted lines closed) minus the white
 *     boards is split into connected regions; the biggest ones are candidates. The
 *     boards are what separates the court from the hall floor around it.
 *  3. A candidate must be mostly enclosed by boards. Its outer edge (holes = players are
 *     filled) is turned into viewing directions, and up to five straight board lines are
 *     fitted with RANSAC. A straight line on the floor is a great circle of directions,
 *     so the fit is exact for any lens. The rounded corners simply fall outside the lines.
 *  4. Metric reconstruction: two parallel side boards give the court's long direction,
 *     an end board gives the short one, and from those the floor plane follows (the
 *     camera's directions are calibrated). The court width scales it to metres; the
 *     length comes from the second end board when seen, otherwise 2 × width. Every
 *     assignment of lines to sides/ends is tried, and the one whose court outline best
 *     overlaps the floor region (IoU) wins. Behind a goal the near end may be out of the
 *     picture — three boards are enough.
 *
 * Verified on synthetic halls (behind a goal 2–4 m up, corner, side, off-centre; same or
 * different floor outside; players on court): found every time, median court-position
 * error 0.5–2.6 m. Coloured sponsor boards still block the floor colour, but if far too
 * little of the edge is white the "enclosed by boards" check rejects the region; then
 * mark the corners by hand.
 */
object CourtDetector {

    data class Result(
        val calibration: CourtCalibration?,
        /** Overlap (IoU) of the fitted court with the detected floor region, 0..1. */
        val fit: Float,
        val lines: Int,
        val lengthMeasured: Boolean,
        val message: String,
    )

    const val GOOD_FIT = 0.85f
    const val MIN_FIT = 0.75f

    private const val WORK_WIDTH = 320
    private const val COLOUR_TOLERANCE = 70

    fun detect(frame: AnalysisFrame, p: PanoramaParams, widthM: Float = CourtCalibration.DEFAULT_WIDTH_M): Result {
        val img = Img.downscale(frame, WORK_WIDTH)
        val w = img.w; val h = img.h; val n = w * h
        val black = BooleanArray(n) { img.sum(it) < 30 }
        val board = BooleanArray(n) { i ->
            val mn = minOf(img.r[i], img.g[i], img.b[i]); val mx = maxOf(img.r[i], img.g[i], img.b[i])
            mn > 150 && mx - mn < 45
        }
        val dirs = Array(n) { i -> dir((i % w + 0.5f) / w, (i / w + 0.5f) / h, p) }

        var best = Result(null, -1f, 0, false, "No court found — mark the corners by hand.")
        for (colour in candidateColours(img, black, board)) {
            val fl = BooleanArray(n) { i -> !black[i] && !board[i] && img.dist(i, colour) < COLOUR_TOLERANCE }
            val closed = erode(dilate(fl, w, h), w, h)
            val m = BooleanArray(n) { (fl[it] || closed[it]) && !board[it] }
            val (labels, sizes) = components(m, w, h)
            val order = sizes.indices.sortedByDescending { sizes[it] }.take(3)
            for (ci in order) {
                if (sizes[ci] < 0.02f * n) break
                val comp = BooleanArray(n) { labels[it] == ci + 1 }
                val r = fitRegion(comp, black, board, dirs, w, h, widthM, p)
                if (r.fit > best.fit) best = r
            }
        }
        return best
    }

    // ── region → court ───────────────────────────────────────────────────────

    private fun fitRegion(
        comp: BooleanArray, black: BooleanArray, board: BooleanArray, dirs: Array<FloatArray>,
        w: Int, h: Int, widthM: Float, p: PanoramaParams,
    ): Result {
        val n = w * h
        val region = fillHoles(comp, w, h)
        // Edge pixels of the region, away from the picture edge and uncovered (black) areas.
        var nearBlack = black
        repeat(3) { nearBlack = dilate(nearBlack, w, h) }
        val nearBoard = dilate(dilate(board, w, h), w, h)
        val edge = ArrayList<Int>()
        for (y in 3 until h - 3) for (x in 3 until w - 3) {
            val i = y * w + x
            if (!region[i] || nearBlack[i]) continue
            if (!region[i - 1] || !region[i + 1] || !region[i - w] || !region[i + w]) edge += i
        }
        if (edge.size < 40) return Result(null, -1f, 0, false, "Too little court edge visible.")
        if (edge.count { nearBoard[it] } < 0.3f * edge.size) return Result(null, -1f, 0, false, "Floor area not enclosed by boards.")

        val pts = edge.map { dirs[it] }
        val thr = 1.5f / w * PanoramaGeometry.panoramaHfovRad(p)
        val lines = fitLines(pts, thr)
        if (lines.size < 3) return Result(null, -1f, lines.size, false, "Only ${lines.size} board lines found.")

        // IoU grid (every 2nd pixel of covered area).
        val gridIdx = ArrayList<Int>()
        for (y in 0 until h step 2) for (x in 0 until w step 2) { val i = y * w + x; if (!black[i]) gridIdx += i }
        val grid = gridIdx.map { dirs[it] }
        val inRegion = BooleanArray(gridIdx.size) { region[gridIdx[it]] }

        var best: Result? = null
        for (ia in lines.indices) for (ib in ia + 1 until lines.size) {
            val na = lines[ia]; val nb = lines[ib]
            val v1 = norm(cross(na, nb)) ?: continue
            for (ic in lines.indices) {
                if (ic == ia || ic == ib) continue
                val nc = lines[ic]
                val v2 = norm(cross(v1, nc)) ?: continue
                var up = norm(cross(v1, v2)) ?: continue
                // Up = away from the floor: the court edge is below the horizon.
                if (pts.sumOf { dot(it, up).toDouble() } > 0) up = FloatArray(3) { -up[it] }
                if (pts.count { dot(it, up) < -1e-3f } < 0.9f * pts.size) continue
                val e1 = v1
                val e2 = cross(up, e1)
                val ba = side(na, up, e2) ?: continue
                val bb = side(nb, up, e2) ?: continue
                val ac = end(nc, up, e1) ?: continue
                val width = abs(ba - bb)
                if (width < 1e-6f) continue
                // Which way the court extends from the end board: where the edge points are.
                val meanA = pts.map { d -> val s = -1f / dot(d, up); dot(d, e1) * s }.average().toFloat()
                val sgn = if (meanA > ac) 1f else -1f
                val lengths = arrayListOf(2f * width to false)
                for (id in lines.indices) {
                    if (id == ia || id == ib || id == ic) continue
                    val nd = lines[id]
                    if (abs(dot(nd, e2)) < 0.05f) {   // perpendicular to the sides → the other end
                        val ad = end(nd, up, e1) ?: continue
                        val len = abs(ad - ac)
                        if ((ad - ac) * sgn > 0 && len / width in 1.2f..3f) lengths += len to true
                    }
                }
                for ((len, measured) in lengths) {
                    val a0 = minOf(ac, ac + sgn * len); val a1 = maxOf(ac, ac + sgn * len)
                    val b0 = minOf(ba, bb); val b1 = maxOf(ba, bb)
                    var inter = 0; var union = 0
                    for (k in grid.indices) {
                        val d = grid[k]; val s = dot(d, up)
                        val inside = s < -1e-4f && run {
                            val t = -1f / s
                            val a = dot(d, e1) * t; val b = dot(d, e2) * t
                            a in a0..a1 && b in b0..b1
                        }
                        if (inside && inRegion[k]) inter++
                        if (inside || inRegion[k]) union++
                    }
                    val iou = inter.toFloat() / max(1, union)
                    if (best == null || iou > best.fit) {
                        val corners = listOf(ac to ba, ac to bb, ac + sgn * len to bb, ac + sgn * len to ba)
                            .map { (a, b) -> FloatArray(3) { a * e1[it] + b * e2[it] - up[it] } }
                        val lengthM = len / width * widthM
                        val cal = CourtCalibration.fromDirections(corners, lengthM, widthM)
                        if (cal != null) {
                            best = Result(cal, iou, lines.size, measured,
                                "Court found automatically (match ${(iou * 100).toInt()} %)")
                        }
                    }
                }
            }
        }
        return best ?: Result(null, -1f, lines.size, false, "Board lines didn't form a court.")
    }

    /** Offset of a side board (parallel to e1) along e2, with the camera 1 unit above the floor. */
    private fun side(n: FloatArray, up: FloatArray, e2: FloatArray): Float? {
        val d = dot(n, e2); return if (abs(d) < 1e-6f) null else dot(n, up) / d
    }

    /** Offset of an end board (parallel to e2) along e1. */
    private fun end(n: FloatArray, up: FloatArray, e1: FloatArray): Float? {
        val d = dot(n, e1); return if (abs(d) < 1e-6f) null else dot(n, up) / d
    }

    /** Great-circle normals of up to five straight edges (RANSAC + least-squares refit). */
    private fun fitLines(pts: List<FloatArray>, thr: Float): List<FloatArray> {
        val rnd = Random(1)
        var remaining = pts.indices.toMutableList()
        val lines = ArrayList<FloatArray>()
        repeat(5) {
            if (remaining.size < 25) return lines
            var bestN: FloatArray? = null; var bestCount = 0
            repeat(400) {
                val a = remaining[rnd.nextInt(remaining.size)]; val b = remaining[rnd.nextInt(remaining.size)]
                val nrm = norm(cross(pts[a], pts[b])) ?: return@repeat
                val c = remaining.count { abs(dot(pts[it], nrm)) < thr }
                if (c > bestCount) { bestCount = c; bestN = nrm }
            }
            var nrm = bestN ?: return lines
            if (bestCount < max(25, (0.05f * pts.size).toInt())) return lines
            var inl = remaining.filter { abs(dot(pts[it], nrm)) < thr }
            repeat(2) {
                nrm = smallestEigenvector(inl.map { pts[it] })
                inl = remaining.filter { abs(dot(pts[it], nrm)) < thr }
            }
            lines += nrm
            val set = inl.toHashSet()
            remaining = remaining.filterNot { it in set }.toMutableList()
        }
        return lines
    }

    /** Normal of the best plane through the origin: smallest eigenvector of Σ d dᵀ (Jacobi). */
    private fun smallestEigenvector(ds: List<FloatArray>): FloatArray {
        val a = Array(3) { DoubleArray(3) }
        for (d in ds) for (i in 0..2) for (j in 0..2) a[i][j] += d[i].toDouble() * d[j]
        val v = Array(3) { i -> DoubleArray(3) { j -> if (i == j) 1.0 else 0.0 } }
        repeat(30) {
            var p = 0; var q = 1
            if (abs(a[0][2]) > abs(a[p][q])) { p = 0; q = 2 }
            if (abs(a[1][2]) > abs(a[p][q])) { p = 1; q = 2 }
            if (abs(a[p][q]) < 1e-12) return@repeat
            val theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
            val t = (if (theta >= 0) 1.0 else -1.0) / (abs(theta) + sqrt(theta * theta + 1))
            val c = 1 / sqrt(t * t + 1); val s = t * c
            for (k in 0..2) {
                val akp = a[k][p]; val akq = a[k][q]
                a[k][p] = c * akp - s * akq; a[k][q] = s * akp + c * akq
            }
            for (k in 0..2) {
                val apk = a[p][k]; val aqk = a[q][k]
                a[p][k] = c * apk - s * aqk; a[q][k] = s * apk + c * aqk
            }
            for (k in 0..2) {
                val vkp = v[k][p]; val vkq = v[k][q]
                v[k][p] = c * vkp - s * vkq; v[k][q] = s * vkp + c * vkq
            }
        }
        val m = (0..2).minByOrNull { a[it][it] }!!
        return norm(FloatArray(3) { v[it][m].toFloat() }) ?: floatArrayOf(0f, 1f, 0f)
    }

    // ── image helpers ────────────────────────────────────────────────────────

    private class Img(val w: Int, val h: Int, val r: IntArray, val g: IntArray, val b: IntArray) {
        fun sum(i: Int) = r[i] + g[i] + b[i]
        fun dist(i: Int, c: IntArray) = abs(r[i] - c[0]) + abs(g[i] - c[1]) + abs(b[i] - c[2])

        companion object {
            fun downscale(f: AnalysisFrame, target: Int): Img {
                val k = max(1, f.width / target)
                val w = f.width / k; val h = f.height / k
                val r = IntArray(w * h); val g = IntArray(w * h); val b = IntArray(w * h)
                for (y in 0 until h) for (x in 0 until w) {
                    var sr = 0; var sg = 0; var sb = 0
                    for (dy in 0 until k) for (dx in 0 until k) {
                        val o = ((y * k + dy) * f.width + x * k + dx) * 4
                        sr += f.rgba[o].toInt() and 0xFF; sg += f.rgba[o + 1].toInt() and 0xFF; sb += f.rgba[o + 2].toInt() and 0xFF
                    }
                    val i = y * w + x; val kk = k * k
                    r[i] = sr / kk; g[i] = sg / kk; b[i] = sb / kk
                }
                return Img(w, h, r, g, b)
            }
        }
    }

    /** The (up to) three most common colours of the lower 70 % of the picture. */
    private fun candidateColours(img: Img, black: BooleanArray, board: BooleanArray): List<IntArray> {
        val counts = HashMap<Int, IntArray>()   // bin → (count, Σr, Σg, Σb)
        var total = 0
        for (y in (img.h * 0.3f).toInt() until img.h) for (x in 0 until img.w) {
            val i = y * img.w + x
            if (black[i] || board[i]) continue
            val key = (img.r[i] / 24) * 10000 + (img.g[i] / 24) * 100 + img.b[i] / 24
            val c = counts.getOrPut(key) { IntArray(4) }
            c[0]++; c[1] += img.r[i]; c[2] += img.g[i]; c[3] += img.b[i]; total++
        }
        return counts.values.sortedByDescending { it[0] }.take(3).filter { it[0] > 0.03f * total }
            .map { intArrayOf(it[1] / it[0], it[2] / it[0], it[3] / it[0]) }
    }

    private fun dilate(a: BooleanArray, w: Int, h: Int) = BooleanArray(a.size) { i ->
        val x = i % w; val y = i / w
        a[i] || (x > 0 && a[i - 1]) || (x < w - 1 && a[i + 1]) || (y > 0 && a[i - w]) || (y < h - 1 && a[i + w])
    }

    private fun erode(a: BooleanArray, w: Int, h: Int) = BooleanArray(a.size) { i ->
        val x = i % w; val y = i / w
        a[i] && (x == 0 || a[i - 1]) && (x == w - 1 || a[i + 1]) && (y == 0 || a[i - w]) && (y == h - 1 || a[i + w])
    }

    /** 4-connected labels (1-based) and component sizes. */
    private fun components(m: BooleanArray, w: Int, h: Int): Pair<IntArray, IntArray> {
        val lab = IntArray(m.size); val sizes = ArrayList<Int>(); val q = IntArray(m.size)
        for (s in m.indices) {
            if (!m[s] || lab[s] != 0) continue
            val id = sizes.size + 1
            var head = 0; var tail = 0; q[tail++] = s; lab[s] = id
            while (head < tail) {
                val i = q[head++]; val x = i % w; val y = i / w
                if (x > 0 && m[i - 1] && lab[i - 1] == 0) { lab[i - 1] = id; q[tail++] = i - 1 }
                if (x < w - 1 && m[i + 1] && lab[i + 1] == 0) { lab[i + 1] = id; q[tail++] = i + 1 }
                if (y > 0 && m[i - w] && lab[i - w] == 0) { lab[i - w] = id; q[tail++] = i - w }
                if (y < h - 1 && m[i + w] && lab[i + w] == 0) { lab[i + w] = id; q[tail++] = i + w }
            }
            sizes += tail
        }
        return lab to sizes.toIntArray()
    }

    /** Region with its holes (players, lines) filled: everything not reachable from the border outside it. */
    private fun fillHoles(comp: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(comp.size); val q = IntArray(comp.size); var head = 0; var tail = 0
        fun push(i: Int) { if (!comp[i] && !out[i]) { out[i] = true; q[tail++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (head < tail) {
            val i = q[head++]; val x = i % w; val y = i / w
            if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
        }
        return BooleanArray(comp.size) { !out[it] }
    }

    // ── vector helpers ───────────────────────────────────────────────────────

    private fun dir(pu: Float, pv: Float, p: PanoramaParams): FloatArray =
        norm(PanoramaGeometry.direction(pu, pv, p)) ?: floatArrayOf(0f, 0f, 1f)

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0],
    )
    private fun norm(v: FloatArray): FloatArray? {
        val l = sqrt(dot(v, v)); return if (l < 1e-6f) null else floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }
}

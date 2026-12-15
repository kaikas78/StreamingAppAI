package com.example.salibandystreamingapp.domain.panorama

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * "Where is the action?" without any ML model: frame differencing on a coarse luma
 * grid of the full-panorama [AnalysisFrame], restricted to the court band
 * ([courtTop]..[courtBottom], fractions of image height) so the crowd in the
 * stands doesn't dominate. Produces a per-column energy profile.
 *
 * Cheap enough to run on every analysis frame (~10 fps) in plain Kotlin.
 */
class MotionActivityAnalyzer(
    private val gridCols: Int = 64,
    private val gridRows: Int = 24,
    private val courtTop: Float = 0.15f,
    private val courtBottom: Float = 1.0f,
    /** Per-cell luma change (0..255) treated as sensor noise / compression flicker. */
    private val noiseLevel: Float = 6f,
) {
    private var previous: FloatArray? = null
    private var prevW = 0
    private var prevH = 0

    fun reset() { previous = null }

    fun analyze(frame: AnalysisFrame): MotionProfile {
        val cells = lumaGrid(frame)
        val prev = previous
        previous = cells
        val sizeChanged = frame.width != prevW || frame.height != prevH
        prevW = frame.width; prevH = frame.height

        val columns = FloatArray(gridCols)
        if (prev == null || sizeChanged) return MotionProfile(columns, 0f)

        val rowStart = (courtTop * gridRows).toInt().coerceIn(0, gridRows - 1)
        val rowEnd = (courtBottom * gridRows).toInt().coerceIn(rowStart + 1, gridRows)
        var total = 0f
        for (r in rowStart until rowEnd) {
            for (c in 0 until gridCols) {
                val i = r * gridCols + c
                val d = abs(cells[i] - prev[i]) - noiseLevel
                if (d > 0f) {
                    columns[c] += d
                    total += d
                }
            }
        }
        return MotionProfile(columns, total)
    }

    /** Mean luma per grid cell, sampling every other pixel in each direction. */
    private fun lumaGrid(frame: AnalysisFrame): FloatArray {
        val sums = FloatArray(gridCols * gridRows)
        val counts = IntArray(gridCols * gridRows)
        val w = frame.width
        val h = frame.height
        val px = frame.rgba
        var y = 0
        while (y < h) {
            val r = (y * gridRows / h).coerceAtMost(gridRows - 1)
            var x = 0
            val rowBase = y * w * 4
            while (x < w) {
                val c = (x * gridCols / w).coerceAtMost(gridCols - 1)
                val o = rowBase + x * 4
                val luma = ((px[o].toInt() and 0xFF) * 77 +
                    (px[o + 1].toInt() and 0xFF) * 150 +
                    (px[o + 2].toInt() and 0xFF) * 29) shr 8
                val idx = r * gridCols + c
                sums[idx] += luma.toFloat()
                counts[idx]++
                x += 2
            }
            y += 2
        }
        for (i in sums.indices) if (counts[i] > 0) sums[i] /= counts[i]
        return sums
    }

    companion object {
        /** Energy-weighted mean column position (0..1), or null when there's no energy. */
        fun centroid(profile: MotionProfile): Float? {
            if (profile.totalEnergy <= 0f) return null
            val n = profile.columnEnergy.size
            var acc = 0f
            for (i in 0 until n) acc += (i + 0.5f) / n * profile.columnEnergy[i]
            return acc / profile.totalEnergy
        }

        /** Energy-weighted standard deviation of column position (0..1 units). */
        fun spread(profile: MotionProfile): Float? {
            val mean = centroid(profile) ?: return null
            val n = profile.columnEnergy.size
            var acc = 0f
            for (i in 0 until n) {
                val d = (i + 0.5f) / n - mean
                acc += d * d * profile.columnEnergy[i]
            }
            return sqrt(acc / profile.totalEnergy)
        }
    }
}

package com.example.salibandystreamingapp.presentation.panorama

import android.graphics.Bitmap
import android.util.Log
import com.example.salibandystreamingapp.domain.panorama.AnalysisFrame
import com.example.salibandystreamingapp.domain.panorama.CourtExtents
import com.example.salibandystreamingapp.domain.panorama.Detection
import com.example.salibandystreamingapp.domain.panorama.FocusTarget
import com.example.salibandystreamingapp.domain.panorama.VirtualCameraRect
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Saves what the AI saw, so following can be tuned offline on real games: the full
 * stitched panorama as JPEG twice a second, plus one log line per saved frame
 * (target, virtual-camera rect, detections, court extents).
 *
 * Files go to the app's own storage, e.g.
 * `Android/data/com.example.streamingappai/files/pano_debug/<date_time>/`.
 * Copy them to a computer over USB. Roughly 1 MB per minute, plus the sharp
 * `hd/` action frames (every 2 s, ≈ 3–5 MB per minute) for training a ball detector.
 */
class AiDebugRecorder(val dir: File) {
    private val log: BufferedWriter
    private var lastMs = Long.MIN_VALUE
    private var index = 0

    init {
        dir.mkdirs()
        log = File(dir, "log.csv").bufferedWriter()
        log.write("frame,t_ms,target_x,target_y,target_w,source,rect_cx,rect_cy,rect_w,rect_h,detections,court_left,court_right,det_xs\n")
    }

    fun record(
        frame: AnalysisFrame,
        target: FocusTarget?,
        rect: VirtualCameraRect,
        detections: List<Detection>,
        court: CourtExtents?,
    ) {
        if (lastMs != Long.MIN_VALUE && frame.timestampMs - lastMs < 500) return
        lastMs = frame.timestampMs
        try {
            val name = String.format(Locale.US, "frame_%06d.jpg", index)
            val bmp = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(frame.rgba))
            FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            bmp.recycle()
            val xs = detections.joinToString(" ") { String.format(Locale.US, "%.3f", it.centerX) }
            log.write(
                String.format(
                    Locale.US, "%d,%d,%s,%s,%s,%s,%.4f,%.4f,%.4f,%.4f,%d,%s,%s,%s\n",
                    index, frame.timestampMs,
                    target?.let { "%.4f".format(Locale.US, it.x) } ?: "",
                    target?.let { "%.4f".format(Locale.US, it.y) } ?: "",
                    target?.let { "%.4f".format(Locale.US, it.widthFraction) } ?: "",
                    target?.source?.name ?: "",
                    rect.centerX, rect.centerY, rect.widthFraction, rect.heightFraction,
                    detections.size,
                    court?.let { "%.4f".format(Locale.US, it.left) } ?: "",
                    court?.let { "%.4f".format(Locale.US, it.right) } ?: "",
                    xs,
                ),
            )
            if (index % 10 == 0) log.flush()
            index++
        } catch (e: Exception) {
            Log.w("AiDebugRecorder", "Saving debug frame failed", e)
        }
    }

    private var hdIndex = 0

    /** Saves a sharp virtual-camera frame (straight from the cameras) for ball-detector training. */
    fun recordHd(frame: AnalysisFrame) {
        try {
            val hd = File(dir, "hd").apply { mkdirs() }
            val bmp = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(frame.rgba))
            FileOutputStream(File(hd, String.format(Locale.US, "hd_%05d_%d.jpg", hdIndex++, frame.timestampMs))).use {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }
            bmp.recycle()
        } catch (e: Exception) {
            Log.w("AiDebugRecorder", "Saving HD frame failed", e)
        }
    }

    fun close() {
        runCatching { log.flush(); log.close() }
    }
}
